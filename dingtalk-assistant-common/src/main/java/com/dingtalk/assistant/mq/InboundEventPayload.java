package com.dingtalk.assistant.mq;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/** JSON DTO for {@link com.dingtalk.assistant.model.InboundEvent} on the wire. */
@Data
@NoArgsConstructor
public class InboundEventPayload {
    private String eventId;
    private String accountId;
    private String botClientId;
    private String msgId;
    private String headersMessageId;
    private String conversationId;
    private String conversationType;
    private String senderStaffId;
    private String senderNick;
    private String sessionWebhook;
    private String text;
    private String agentId;
    private String agentType;
    private String sessionKey;
    private Map<String, Object> raw;
}
