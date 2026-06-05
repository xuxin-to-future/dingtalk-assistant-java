package com.dingtalk.assistant.model;

import java.util.Map;

/** Normalized event published by Gateway to Agent Service. */
public final class InboundEvent {
    private final String eventId;
    private final String accountId;
    private final String botClientId;
    private final String msgId;
    private final String headersMessageId;
    private final String conversationId;
    private final ConversationType conversationType;
    private final String senderStaffId;
    private final String senderNick;
    private final String sessionWebhook;
    private final String text;
    private final String agentId;
    private final AgentType agentType;
    private final String sessionKey;
    private final Map<String, Object> raw;

    public InboundEvent(
        String eventId, String accountId, String botClientId, String msgId,
        String headersMessageId, String conversationId, ConversationType conversationType,
        String senderStaffId, String senderNick, String sessionWebhook, String text,
        String agentId, AgentType agentType, String sessionKey, Map<String, Object> raw
    ) {
        this.eventId = eventId;
        this.accountId = accountId;
        this.botClientId = botClientId;
        this.msgId = msgId;
        this.headersMessageId = headersMessageId;
        this.conversationId = conversationId;
        this.conversationType = conversationType;
        this.senderStaffId = senderStaffId;
        this.senderNick = senderNick;
        this.sessionWebhook = sessionWebhook;
        this.text = text;
        this.agentId = agentId;
        this.agentType = agentType;
        this.sessionKey = sessionKey;
        this.raw = raw;
    }

    public String eventId() { return eventId; }
    public String accountId() { return accountId; }
    public String botClientId() { return botClientId; }
    public String msgId() { return msgId; }
    public String headersMessageId() { return headersMessageId; }
    public String conversationId() { return conversationId; }
    public ConversationType conversationType() { return conversationType; }
    public String senderStaffId() { return senderStaffId; }
    public String senderNick() { return senderNick; }
    public String sessionWebhook() { return sessionWebhook; }
    public String text() { return text; }
    public String agentId() { return agentId; }
    public AgentType agentType() { return agentType; }
    public String sessionKey() { return sessionKey; }
    public Map<String, Object> raw() { return raw; }
}
