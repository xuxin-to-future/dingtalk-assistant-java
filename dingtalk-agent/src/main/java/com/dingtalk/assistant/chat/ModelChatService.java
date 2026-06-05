package com.dingtalk.assistant.chat;

import com.dingtalk.assistant.agent.Agent;
import com.dingtalk.assistant.agent.DirectReplyAgent;
import com.dingtalk.assistant.agent.LlmStreamAgent;
import com.dingtalk.assistant.config.DingTalkProperties;
import com.dingtalk.assistant.config.LlmProperties;
import com.dingtalk.assistant.dingtalk.DingTalkApiClient;
import com.dingtalk.assistant.model.AgentResult;
import com.dingtalk.assistant.model.InboundEvent;
import com.dingtalk.assistant.model.SessionState;
import com.dingtalk.assistant.store.AssistantStore;
import com.dingtalk.assistant.dws.DwsCommandHandler;
import com.dingtalk.assistant.dws.DwsCliClient;
import com.dingtalk.assistant.todo.DingTalkTodoService;
import com.dingtalk.assistant.todo.TodoCreateResult;
import com.dingtalk.assistant.todo.TodoIntent;
import com.dingtalk.assistant.todo.TodoIntentMatcher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Demo 智能客服对话编排（agent-layer 关闭时的主路径）。
 * <p>优先级：新会话命令 → 待办意图 → dws 技能 → LLM/规则 Agent。</p>
 */
@Slf4j
@Service
public class ModelChatService {

    private static final Set<String> NEW_SESSION_COMMANDS = new HashSet<>(Arrays.asList(
        "/new", "/reset", "/clear", "新会话", "重新开始", "清空会话"
    ));

    private final AssistantStore store;
    private final LlmProperties llmProps;
    private final DingTalkProperties dingtalkProps;
    private final DingTalkApiClient dingtalkClient;
    private final DingTalkTodoService todoService;
    private final DwsCliClient dwsCli;
    private final DwsCommandHandler dwsCommandHandler;
    private Agent chatAgent;

    public ModelChatService(AssistantStore store, LlmProperties llmProps,
                            DingTalkProperties dingtalkProps, DingTalkApiClient dingtalkClient,
                            DingTalkTodoService todoService, DwsCliClient dwsCli,
                            DwsCommandHandler dwsCommandHandler) {
        this.store = store;
        this.llmProps = llmProps;
        this.dingtalkProps = dingtalkProps;
        this.dingtalkClient = dingtalkClient;
        this.todoService = todoService;
        this.dwsCli = dwsCli;
        this.dwsCommandHandler = dwsCommandHandler;
    }

    /** 按配置选择 LlmStreamAgent（AI Card 流式）或 DirectReplyAgent（无 API Key 时规则兜底）。 */
    @PostConstruct
    void init() {
        if (dingtalkProps.isLlmEnabled() && llmProps.isConfigured()) {
            chatAgent = new LlmStreamAgent(llmProps, dingtalkProps, dwsCli, dingtalkClient, store);
            log.info("Model chat: LLM model={}", llmProps.getChat().getModel());
        } else if (llmProps.isConfigured()) {
            chatAgent = new LlmStreamAgent(llmProps, dingtalkProps, dwsCli, dingtalkClient, store);
            log.info("Model chat: LLM model={} (llm-enabled flag off, still using API key)",
                llmProps.getChat().getModel());
        } else {
            chatAgent = new DirectReplyAgent();
            log.warn("Model chat: no LLM API key in application.yml — using rule-based fallback");
        }
    }

    /**
     * 处理单条入站消息并返回 Agent 结果（由 AgentService 负责发 MQ 回复）。
     */
    public AgentResult chat(InboundEvent event) {
        String text = event.text() != null ? event.text().trim() : "";

        // 1. 新会话：清空 Redis Session 历史
        if (isNewSessionCommand(text)) {
            SessionState session = store.getOrCreateSession(event.sessionKey());
            session.getMessages().clear();
            session.setActiveWorkflowId(null);
            session.setCurrentStepId(null);
            session.getWorkflowData().clear();
            session.setHandoffStatus("active");
            store.saveSession(session);
            return AgentResult.reply("已开启新会话，请继续提问。");
        }
        // 2. 未配置 API Key 时提前返回提示
        if (dingtalkProps.isLlmEnabled() && !llmProps.isConfigured()) {
            return AgentResult.reply("未配置大模型 API Key，请在 application.yml 的 spring.ai.openai.api-key 中填写。");
        }

        // 3. 钉钉待办规则意图（如「创建待办：xxx」）
        if (dingtalkProps.isTodoEnabled()) {
            AgentResult todoResult = tryHandleTodoCreate(event, text);
            if (todoResult != null) {
                return todoResult;
            }
        }

        // 4. dws CLI 技能（表格/日历等，需本机安装 dws）
        AgentResult dwsResult = dwsCommandHandler.tryHandle(text);
        if (dwsResult != null) {
            return dwsResult;
        }

        // 5. LLM 流式 AI Card 或规则回复
        return chatAgent.run(event);
    }

    /** 匹配待办创建意图并调用 DingTalkTodoService。 */
    private AgentResult tryHandleTodoCreate(InboundEvent event, String text) {
        TodoIntent intent = TodoIntentMatcher.match(text);
        if (intent == null) {
            return null;
        }
        TodoCreateResult result = todoService.createForUser(event.senderStaffId(), intent);
        if (result.isSuccess()) {
            return AgentResult.reply(result.getMessage());
        }
        return AgentResult.reply(result.getMessage());
    }

    private static boolean isNewSessionCommand(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        String normalized = text.trim().toLowerCase();
        return NEW_SESSION_COMMANDS.contains(normalized) || NEW_SESSION_COMMANDS.contains(text.trim());
    }
}
