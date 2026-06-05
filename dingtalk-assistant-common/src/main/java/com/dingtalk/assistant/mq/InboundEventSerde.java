package com.dingtalk.assistant.mq;

import com.dingtalk.assistant.model.AgentType;
import com.dingtalk.assistant.model.ConversationType;
import com.dingtalk.assistant.model.InboundEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

/**
 * Gateway ↔ Agent 入站消息 JSON 序列化。
 * <p>使用 {@link InboundEventPayload} 作为 MQ 传输 DTO，与领域模型 {@link InboundEvent} 互转。</p>
 */
@Component
public class InboundEventSerde {

    private final ObjectMapper json;

    public InboundEventSerde(ObjectMapper json) {
        this.json = json;
    }

    /** 将 InboundEvent 序列化为 JSON 字符串，供 Rabbit/Redis 发布。 */
    public String toJson(InboundEvent event) {
        try {
            return json.writeValueAsString(toPayload(event));
        } catch (Exception e) {
            throw new IllegalStateException("Serialize InboundEvent failed: " + event.eventId(), e);
        }
    }

    /** 从 MQ 消息体反序列化为 InboundEvent。 */
    public InboundEvent fromJson(String body) {
        try {
            InboundEventPayload p = json.readValue(body, InboundEventPayload.class);
            return fromPayload(p);
        } catch (Exception e) {
            throw new IllegalStateException("Deserialize InboundEvent failed", e);
        }
    }

    /** 领域模型 → MQ 传输对象。 */
    static InboundEventPayload toPayload(InboundEvent e) {
        InboundEventPayload p = new InboundEventPayload();
        p.setEventId(e.eventId());
        p.setAccountId(e.accountId());
        p.setBotClientId(e.botClientId());
        p.setMsgId(e.msgId());
        p.setHeadersMessageId(e.headersMessageId());
        p.setConversationId(e.conversationId());
        p.setConversationType(e.conversationType().name());
        p.setSenderStaffId(e.senderStaffId());
        p.setSenderNick(e.senderNick());
        p.setSessionWebhook(e.sessionWebhook());
        p.setText(e.text());
        p.setAgentId(e.agentId());
        p.setAgentType(e.agentType().name());
        p.setSessionKey(e.sessionKey());
        p.setRaw(e.raw());
        return p;
    }

    /** MQ 传输对象 → 领域模型。 */
    static InboundEvent fromPayload(InboundEventPayload p) {
        ConversationType ct = ConversationType.valueOf(p.getConversationType());
        AgentType at = AgentType.valueOf(p.getAgentType());
        return new InboundEvent(
            p.getEventId(), p.getAccountId(), p.getBotClientId(), p.getMsgId(),
            p.getHeadersMessageId(), p.getConversationId(), ct,
            p.getSenderStaffId(), p.getSenderNick(), p.getSessionWebhook(), p.getText(),
            p.getAgentId(), at, p.getSessionKey(), p.getRaw()
        );
    }
}
