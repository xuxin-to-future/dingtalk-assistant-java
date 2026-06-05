package com.dingtalk.assistant.model;

import java.util.Map;

/** Card button click callback received via TOPIC_CARD WebSocket frame. */
public final class CardActionEvent {
    private final String cardInstanceId;
    private final String outTrackId;
    private final String userId;
    private final String conversationId;
    private final String callbackKey;
    private final String conversationType;
    private final String botClientId;
    private final Map<String, Object> raw;

    public CardActionEvent(String cardInstanceId, String outTrackId, String userId,
                           String conversationId, String callbackKey, String conversationType,
                           String botClientId, Map<String, Object> raw) {
        this.cardInstanceId = cardInstanceId;
        this.outTrackId = outTrackId;
        this.userId = userId;
        this.conversationId = conversationId;
        this.callbackKey = callbackKey;
        this.conversationType = conversationType;
        this.botClientId = botClientId;
        this.raw = raw;
    }

    public String cardInstanceId() { return cardInstanceId; }
    public String outTrackId() { return outTrackId; }
    public String userId() { return userId; }
    public String conversationId() { return conversationId; }
    public String callbackKey() { return callbackKey; }
    public String conversationType() { return conversationType; }
    public String botClientId() { return botClientId; }
    public Map<String, Object> raw() { return raw; }
}
