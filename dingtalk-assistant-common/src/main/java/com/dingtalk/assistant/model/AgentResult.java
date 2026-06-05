package com.dingtalk.assistant.model;

/** Result returned by an agent implementation. */
public final class AgentResult {
    private final String content;
    private final boolean handoffRequested;
    private final String ticketId;
    private final boolean alreadyReplied;

    public AgentResult(String content, boolean handoffRequested, String ticketId, boolean alreadyReplied) {
        this.content = content;
        this.handoffRequested = handoffRequested;
        this.ticketId = ticketId;
        this.alreadyReplied = alreadyReplied;
    }

    /** Gateway should send this as a text reply. */
    public static AgentResult reply(String content) {
        return new AgentResult(content, false, null, false);
    }

    /** Agent already sent reply (e.g. via AI Card), skip gateway text send. */
    public static AgentResult alreadyReplied(String content) {
        return new AgentResult(content, false, null, true);
    }

    public String content() { return content; }
    public boolean handoffRequested() { return handoffRequested; }
    public String ticketId() { return ticketId; }
    public boolean alreadyReplied() { return alreadyReplied; }
}
