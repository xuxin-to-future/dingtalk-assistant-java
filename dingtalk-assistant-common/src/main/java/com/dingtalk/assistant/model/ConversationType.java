package com.dingtalk.assistant.model;

public enum ConversationType {
    DIRECT("direct"),
    GROUP("group");

    private final String value;

    ConversationType(String value) { this.value = value; }

    public String getValue() { return value; }

    public static ConversationType fromDingTalk(String raw) {
        return "1".equals(raw) ? DIRECT : GROUP;
    }
}
