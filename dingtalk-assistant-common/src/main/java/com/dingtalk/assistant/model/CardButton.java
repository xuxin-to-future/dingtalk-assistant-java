package com.dingtalk.assistant.model;

/** Button definition for interactive AI Cards. */
public final class CardButton {
    private final String key;
    private final String title;
    private final String type;  // "primary" | "default" | "danger"

    public CardButton(String key, String title, String type) {
        this.key = key;
        this.title = title;
        this.type = type;
    }

    public String key() { return key; }
    public String title() { return title; }
    public String type() { return type; }
}
