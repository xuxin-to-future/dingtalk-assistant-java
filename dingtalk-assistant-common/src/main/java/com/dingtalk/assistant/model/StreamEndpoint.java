package com.dingtalk.assistant.model;

/** Result of registering for a DingTalk Stream connection. */
public final class StreamEndpoint {
    private final String endpoint;
    private final String ticket;

    public StreamEndpoint(String endpoint, String ticket) {
        this.endpoint = endpoint;
        this.ticket = ticket;
    }

    public String endpoint() { return endpoint; }
    public String ticket() { return ticket; }
}
