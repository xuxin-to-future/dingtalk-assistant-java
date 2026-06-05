package com.dingtalk.assistant.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Agent → Gateway 回复指令 JSON 序列化。
 */
@Component
public class ReplyCommandSerde {

    private final ObjectMapper json;

    public ReplyCommandSerde(ObjectMapper json) {
        this.json = json;
    }

    /** 将 ReplyCommand 序列化为 JSON，发布到 reply.outbound 队列。 */
    public String toJson(ReplyCommand cmd) {
        try {
            Map<String, Object> m = new HashMap<>();
            m.put("type", cmd.getType().name());
            m.put("eventId", cmd.getEventId());
            m.put("botClientId", cmd.getBotClientId());
            m.put("msgId", cmd.getMsgId());
            m.put("sessionWebhook", cmd.getSessionWebhook());
            m.put("conversationId", cmd.getConversationId());
            m.put("sessionKey", cmd.getSessionKey());
            m.put("senderStaffId", cmd.getSenderStaffId());
            m.put("content", cmd.getContent());
            m.put("alreadyReplied", cmd.isAlreadyReplied());
            return json.writeValueAsString(m);
        } catch (Exception e) {
            throw new IllegalStateException("Serialize ReplyCommand failed", e);
        }
    }

    /** 从 Gateway 消费的 JSON 反序列化为 ReplyCommand。 */
    public ReplyCommand fromJson(String body) {
        try {
            Map<?, ?> m = json.readValue(body, Map.class);
            ReplyCommand.Type type = ReplyCommand.Type.valueOf(String.valueOf(m.get("type")));
            return new ReplyCommand(
                type,
                str(m, "eventId"),
                str(m, "botClientId"),
                str(m, "msgId"),
                str(m, "sessionWebhook"),
                str(m, "conversationId"),
                str(m, "sessionKey"),
                str(m, "senderStaffId"),
                str(m, "content"),
                bool(m, "alreadyReplied")
            );
        } catch (Exception e) {
            throw new IllegalStateException("Deserialize ReplyCommand failed", e);
        }
    }

    private static String str(Map<?, ?> m, String key) {
        Object v = m.get(key);
        return v != null ? v.toString() : null;
    }

    private static boolean bool(Map<?, ?> m, String key) {
        Object v = m.get(key);
        return v != null && Boolean.parseBoolean(v.toString());
    }
}
