package com.dingtalk.assistant.agent;

import com.dingtalk.assistant.chat.ModelChatService;
import com.dingtalk.assistant.config.AssistantProperties;
import com.dingtalk.assistant.config.LlmProperties;
import com.dingtalk.assistant.dingtalk.DingTalkApiClient;
import com.dingtalk.assistant.gateway.ReplyEnhancements;
import com.dingtalk.assistant.mq.ReplyCommandPublisher;
import com.dingtalk.assistant.model.*;
import com.dingtalk.assistant.store.AssistantStore;
import com.dingtalk.assistant.mq.memory.MemoryInboundEventPublisher;
import com.dingtalk.assistant.workflow.WorkflowEngine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Agent 消费侧编排（独立进程 dingtalk-agent）。
 * <p>
 * 从 RabbitMQ 消费 {@link InboundEvent}，调用模型/待办等能力，
 * 通过 {@link ReplyCommandPublisher} 将回复指令发回 Gateway（禁止直连钉钉发文本，AI Card 除外）。
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentService {

    private final AssistantStore store;
    private final ReplyCommandPublisher replyPublisher;
    private final ReplyEnhancements enhancements;
    private final AssistantProperties assistantProps;
    private final ModelChatService modelChatService;
    private final WorkflowEngine workflowEngine;
    private final DingTalkApiClient dingtalkClient;
    private final LlmProperties llmProps;

    @Autowired(required = false)
    private MemoryInboundEventPublisher memoryPublisher;

    private WorkflowAgent workflowAgent;
    /** 同 sessionKey 串行处理，避免同一会话并发乱序 */
    private final ConcurrentHashMap<String, SessionLockEntry> sessionLocks = new ConcurrentHashMap<>();
    private static final long SESSION_LOCK_TTL_SEC = 300;

    static final class SessionLockEntry {
        final ReentrantLock lock;
        final long lastUsedMs;
        SessionLockEntry(ReentrantLock lock, long lastUsedMs) {
            this.lock = lock;
            this.lastUsedMs = lastUsedMs;
        }
    }

    @PostConstruct
    void init() {
        if (assistantProps.isAgentLayerEnabled()) {
            workflowAgent = new WorkflowAgent(workflowEngine, store, dingtalkClient, llmProps);
            log.info("Agent layer enabled (Main/Customer not yet implemented)");
        } else {
            log.info("Model chat mode: defaultAgent={} llm={}",
                assistantProps.getDefaultAgentId(),
                llmProps.isConfigured() ? llmProps.getChat().getModel() : "not configured");
        }
    }

    /**
     * MQ 消费者入口：按 sessionKey 加锁后处理单条入站事件。
     *
     * @param event Gateway 已写入 Session 用户消息后的入站契约
     */
    public void process(InboundEvent event) {
        SessionLockEntry lockEntry = getSessionLock(event.sessionKey());
        boolean waited = false;
        if (!lockEntry.lock.tryLock()) {
            // 同会话上一条仍在处理：通知 Gateway 发排队 ACK（经 reply 队列）
            replyPublisher.publishQueueBusy(event);
            waited = true;
            lockEntry.lock.lock();
        }
        try {
            if (waited) {
                log.info("Processing queued message: {}", event.eventId());
            }
            processEvent(event);
        } finally {
            lockEntry.lock.unlock();
            cleanupExpiredLocks();
        }
    }

    /** 离线 demo：从内存队列取一条（多模块拆分后一般不用）。 */
    public void runOnce() throws InterruptedException {
        if (memoryPublisher == null) {
            throw new IllegalStateException("runOnce requires assistant.mq.type=memory (demo profile)");
        }
        process(memoryPublisher.take());
    }

    /**
     * 单条事件处理主流程。
     *
     * <p>步骤：</p>
     * <ol>
     *   <li>幂等：已 AGENT_DONE/REPLIED 则跳过（MQ 重投）</li>
     *   <li>跨实例 processing 锁：忙则发 QUEUE_BUSY_ACK</li>
     *   <li>调用 ModelChatService / Workflow 等得到 AgentResult</li>
     *   <li>增强回复文案（空回复兜底、群 @ 前缀）</li>
     *   <li>文本 → TEXT_REPLY 队列；AI Card 已流式发出 → RECALL_EMOTION</li>
     * </ol>
     */
    private void processEvent(InboundEvent event) {
        MessageStatus existing = store.getMessageStatus(event.eventId());
        if (existing == MessageStatus.AGENT_DONE || existing == MessageStatus.REPLIED) {
            log.info("Skip already processed event: {}", event.eventId());
            return;
        }
        log.info("Processing: {} type={} agent={}", event.eventId(),
            event.agentType(), event.agentId());

        boolean processingStarted = store.tryStartSessionProcessing(event.sessionKey());
        if (!processingStarted && store.isSessionProcessing(event.sessionKey())) {
            replyPublisher.publishQueueBusy(event);
        }

        try {
            store.setMessageStatus(event.eventId(), MessageStatus.PROCESSING);

            AgentResult result = resolveResult(event);

            log.info("Done: {} content_len={} already_replied={}",
                event.eventId(), result.content().length(), result.alreadyReplied());
            store.setMessageStatus(event.eventId(), MessageStatus.AGENT_DONE);

            String replyText = enhancements.enhanceReply(result.content(), event);

            if (!result.alreadyReplied()) {
                // Gateway ReplyDispatcher 负责 webhook 发送与 assistant 消息写入 Session
                replyPublisher.publishTextReply(event, replyText);
                store.setMessageStatus(event.eventId(), MessageStatus.REPLIED);
            } else {
                // AI Card 已流式发出；须落库 assistant 轮次，否则下轮 LLM 只见连续 user 消息会重复作答
                persistAssistantTurn(event.sessionKey(), result.content());
                replyPublisher.publishRecallEmotion(event);
                store.setMessageStatus(event.eventId(), MessageStatus.REPLIED);
            }
        } catch (Exception e) {
            store.setMessageStatus(event.eventId(), MessageStatus.FAILED);
            log.error("Event FAILED: {}", event.eventId(), e);
        } finally {
            store.endSessionProcessing(event.sessionKey());
        }
    }

    /**
     * 根据 agentType 选择执行体；当前 demo 主要走 {@link ModelChatService}。
     */
    private AgentResult resolveResult(InboundEvent event) {
        if (!assistantProps.isAgentLayerEnabled()) {
            return modelChatService.chat(event);
        }
        switch (event.agentType()) {
            case CUSTOMER_SERVICE:
                return AgentResult.reply("Customer Agent: not implemented");
            case WORKFLOW:
                if (workflowAgent != null) {
                    return workflowAgent.run(event);
                }
                return AgentResult.reply("Workflow Agent: not configured");
            case MAIN_ORCHESTRATOR:
                return AgentResult.reply("Main Agent: not implemented");
            case MODEL_CHAT:
            default:
                return modelChatService.chat(event);
        }
    }

    /** 获取或创建会话级互斥锁。 */
    private SessionLockEntry getSessionLock(String sessionKey) {
        SessionLockEntry newEntry = new SessionLockEntry(new ReentrantLock(), System.currentTimeMillis());
        SessionLockEntry existing = sessionLocks.putIfAbsent(sessionKey, newEntry);
        SessionLockEntry entry = existing != null ? existing : newEntry;
        sessionLocks.put(sessionKey, new SessionLockEntry(entry.lock, System.currentTimeMillis()));
        return entry;
    }

    private void cleanupExpiredLocks() {
        long now = System.currentTimeMillis();
        sessionLocks.entrySet().removeIf(e ->
            now - e.getValue().lastUsedMs > SESSION_LOCK_TTL_SEC * 1000);
    }

    /** AI Card / 工作流卡片路径：回复不经 TEXT_REPLY，在此补写 assistant 历史。 */
    private void persistAssistantTurn(String sessionKey, String content) {
        if (content == null || content.isEmpty()) {
            return;
        }
        SessionState session = store.getOrCreateSession(sessionKey);
        session.append("assistant", content);
        store.saveSession(session);
    }
}
