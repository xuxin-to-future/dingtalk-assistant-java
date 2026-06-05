package com.dingtalk.assistant.gateway;

import com.dingtalk.assistant.model.*;
import com.dingtalk.assistant.store.AssistantStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 接入层门面（架构 §3.1）。
 * <p>
 * 职责：Policy、Bindings、Session 写入、Outbox 入队、回复增强；
 * 将 {@link com.dingtalk.assistant.model.InboundEvent} 经 {@link InboundOutboxDispatchService} 投递 MQ。
 * 禁止在本类中调用 LLM。
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DingTalkGateway {

    private final InboundOutboxDispatchService inboundDispatch;
    private final AssistantStore store;
    private final PolicyEngine policy;
    private final BindingResolver bindingResolver;
    private final SessionManager sessionManager;

    /**
     * 处理 Stream 机器人消息回调（TOPIC_ROBOT）。
     *
     * <p>步骤：</p>
     * <ol>
     *   <li>校验必填字段，生成 eventId</li>
     *   <li>Policy：群聊未 @ 则丢弃</li>
     *   <li>Bindings：固定路由（不做 LLM 意图路由）</li>
     *   <li>Session：追加 user 消息；转人工则跳过</li>
     *   <li>Outbox 双路径：落 MySQL → 即时 MQ → 成功后 Redis 幂等</li>
     * </ol>
     */
    @SuppressWarnings("unchecked")
    public InboundEvent handleStreamCallback(RawDingTalkCallback callback) {
        Map<String, Object> data = callback.data();
        log.info("Gateway handling callback: headers_message_id={}", callback.headersMessageId());

        // 1. 必填字段
        String msgId = requiredString(data, "msgId");
        String botClientId = requiredString(data, "robotCode");
        String eventId = "dingtalk:" + botClientId + ":" + msgId;
        String inboundKey = InboundOutboxDispatchService.inboundKey(botClientId, msgId);

        // 2. 会话类型与正文
        String ct = data.getOrDefault("conversationType", "1").toString();
        ConversationType conversationType = ConversationType.fromDingTalk(ct);
        String text = extractText(data);
        log.info("Message text: {}", text.length() > 100 ? text.substring(0, 100) : text);

        // 3. Policy（群聊须 @ 机器人）
        boolean isInAtList = Boolean.TRUE.equals(data.getOrDefault("isInAtList", true));
        if (!policy.allowMessage(conversationType, isInAtList)) {
            store.setMessageStatus(eventId, MessageStatus.FAILED);
            log.warn("Policy rejected: {}", eventId);
            return null;
        }

        // 4. Layer-0 绑定
        String senderStaffId = data.getOrDefault("senderStaffId",
            data.getOrDefault("senderId", "unknown")).toString();
        String conversationId = requiredString(data, "conversationId");
        RouteDecision route = bindingResolver.resolve(
            callback.accountId(), conversationType, conversationId, senderStaffId);
        log.info("Binding: agent_id={} agent_type={}", route.agentId(), route.agentType());

        // 5. Session：入队前写入 user 轮次
        String sessionKey = sessionManager.buildSessionKey(
            route.agentId(), callback.accountId(), conversationType,
            conversationId, senderStaffId
        );
        SessionState session = sessionManager.loadSession(sessionKey);
        if ("manual".equalsIgnoreCase(session.getHandoffStatus())) {
            store.setMessageStatus(eventId, MessageStatus.FAILED);
            log.info("Skipped AI (handoff manual): {}", sessionKey);
            return null;
        }
        session.append("user", text);
        sessionManager.persist(session);

        String sessionWebhook = data.getOrDefault("sessionWebhook", "").toString();

        // 6. 组装 InboundEvent
        InboundEvent event = new InboundEvent(
            eventId, callback.accountId(), botClientId, msgId,
            callback.headersMessageId(), conversationId, conversationType,
            senderStaffId,
            data.getOrDefault("senderNick", "unknown").toString(),
            sessionWebhook, text,
            route.agentId(), route.agentType(), sessionKey,
            data
        );

        // 7. Outbox 入队（MySQL + MQ + 成功后 Redis 幂等）
        if (!inboundDispatch.dispatch(event, inboundKey)) {
            return null;
        }
        return event;
    }

    /** 处理交互卡片按钮回调（TOPIC_CARD）。 */
    public InboundEvent handleCardAction(CardActionEvent cardAction, String accountId) {
        log.info("Card action: cardId={} key={} userId={}",
            cardAction.cardInstanceId(), cardAction.callbackKey(), cardAction.userId());

        String msgId = "card-" + cardAction.outTrackId();
        String eventId = "dingtalk:card:" + cardAction.botClientId() + ":" + cardAction.outTrackId();
        String inboundKey = InboundOutboxDispatchService.inboundKey(cardAction.botClientId(), msgId);

        String conversationId = cardAction.conversationId();
        if (conversationId == null || conversationId.isEmpty()) {
            conversationId = cardAction.userId();
        }

        Map<String, Object> raw = new java.util.HashMap<>(cardAction.raw());
        raw.put("callbackKey", cardAction.callbackKey());
        raw.put("isCardCallback", true);
        raw.put("cardInstanceId", cardAction.cardInstanceId());

        ConversationType ct = "1".equals(cardAction.conversationType())
            ? ConversationType.DIRECT : ConversationType.GROUP;
        String text = cardAction.callbackKey();

        RouteDecision route = bindingResolver.resolve(
            accountId, ct, conversationId, cardAction.userId());
        String sessionKey = sessionManager.buildSessionKey(
            route.agentId(), accountId, ct, conversationId, cardAction.userId()
        );
        SessionState session = sessionManager.loadSession(sessionKey);
        if ("manual".equalsIgnoreCase(session.getHandoffStatus())) {
            store.setMessageStatus(eventId, MessageStatus.FAILED);
            log.info("Card action skipped (handoff manual): {}", sessionKey);
            return null;
        }
        session.append("user", text);
        sessionManager.persist(session);

        InboundEvent event = new InboundEvent(
            eventId, accountId, cardAction.botClientId(), msgId,
            "", conversationId, ct,
            cardAction.userId(), "User", "",
            text, route.agentId(), route.agentType(),
            sessionKey, raw
        );

        if (!inboundDispatch.dispatch(event, inboundKey)) {
            return null;
        }
        log.info("Card action queued: eventId={} key={}", eventId, cardAction.callbackKey());
        return event;
    }

    @SuppressWarnings("unchecked")
    private static String extractText(Map<String, Object> data) {
        Object textObj = data.get("text");
        if (textObj instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) textObj;
            Object content = m.get("content");
            if (content != null) {
                return content.toString().trim();
            }
        }
        Object content = data.get("content");
        return content != null ? content.toString().trim() : "";
    }

    private static String requiredString(Map<String, Object> data, String key) {
        Object val = data.get(key);
        if (val == null || val.toString().trim().isEmpty()) {
            throw new IllegalArgumentException("Missing required field: " + key);
        }
        return val.toString();
    }
}
