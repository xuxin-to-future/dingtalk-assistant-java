package com.dingtalk.assistant.mq;

/**
 * 跨进程回复指令（Agent 发布，Gateway 消费）。
 * <p>文本回复必须经 Gateway {@link com.dingtalk.assistant.gateway.ReplyDispatcher} 出站。</p>
 */
public final class ReplyCommand {

    /** 回复命令类型 */
    public enum Type {
        /** 最终文本，由 Gateway webhook 发送 */
        TEXT_REPLY,
        /** 同会话忙，Gateway 发排队 ACK */
        QUEUE_BUSY_ACK,
        /** AI Card 已回复，仅撤回思考表情 */
        RECALL_EMOTION
    }

    private final Type type;
    private final String eventId;
    private final String botClientId;
    private final String msgId;
    private final String sessionWebhook;
    private final String conversationId;
    private final String sessionKey;
    private final String senderStaffId;
    private final String content;
    private final boolean alreadyReplied;

    public ReplyCommand(Type type, String eventId, String botClientId, String msgId,
                        String sessionWebhook, String conversationId, String sessionKey,
                        String senderStaffId, String content, boolean alreadyReplied) {
        this.type = type;
        this.eventId = eventId;
        this.botClientId = botClientId;
        this.msgId = msgId;
        this.sessionWebhook = sessionWebhook;
        this.conversationId = conversationId;
        this.sessionKey = sessionKey;
        this.senderStaffId = senderStaffId;
        this.content = content;
        this.alreadyReplied = alreadyReplied;
    }

    /** 构造文本回复命令（含 webhook、sessionKey 等上下文）。 */
    public static ReplyCommand textReply(com.dingtalk.assistant.model.InboundEvent event, String content) {
        return new ReplyCommand(Type.TEXT_REPLY, event.eventId(), event.botClientId(), event.msgId(),
            event.sessionWebhook(), event.conversationId(), event.sessionKey(),
            event.senderStaffId(), content, false);
    }

    public static ReplyCommand queueBusy(com.dingtalk.assistant.model.InboundEvent event) {
        return new ReplyCommand(Type.QUEUE_BUSY_ACK, event.eventId(), event.botClientId(), event.msgId(),
            event.sessionWebhook(), event.conversationId(), event.sessionKey(),
            event.senderStaffId(), null, false);
    }

    public static ReplyCommand recallEmotion(com.dingtalk.assistant.model.InboundEvent event) {
        return new ReplyCommand(Type.RECALL_EMOTION, event.eventId(), event.botClientId(), event.msgId(),
            event.sessionWebhook(), event.conversationId(), event.sessionKey(),
            event.senderStaffId(), null, true);
    }

    public Type getType() { return type; }
    public String getEventId() { return eventId; }
    public String getBotClientId() { return botClientId; }
    public String getMsgId() { return msgId; }
    public String getSessionWebhook() { return sessionWebhook; }
    public String getConversationId() { return conversationId; }
    public String getSessionKey() { return sessionKey; }
    public String getSenderStaffId() { return senderStaffId; }
    public String getContent() { return content; }
    public boolean isAlreadyReplied() { return alreadyReplied; }
}
