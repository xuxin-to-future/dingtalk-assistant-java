package com.dingtalk.assistant.model;

import java.util.Map;

/** A simplified Stream callback from DingTalk. */
public final class RawDingTalkCallback {
    private final String accountId;
    private final String headersMessageId;
    private final Map<String, Object> data;

    public RawDingTalkCallback(String accountId, String headersMessageId, Map<String, Object> data) {
        this.accountId = accountId;
        this.headersMessageId = headersMessageId;
        this.data = data;
    }

    public String accountId() { return accountId; }
    public String headersMessageId() { return headersMessageId; }
    public Map<String, Object> data() { return data; }
}
