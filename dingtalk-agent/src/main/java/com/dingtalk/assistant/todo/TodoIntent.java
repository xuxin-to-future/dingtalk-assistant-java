package com.dingtalk.assistant.todo;

/** Parsed user intent to create a todo. */
public final class TodoIntent {

    private final String title;
    private final Integer priority;
    private final Long dueTimeMs;

    public TodoIntent(String title, Integer priority, Long dueTimeMs) {
        this.title = title;
        this.priority = priority;
        this.dueTimeMs = dueTimeMs;
    }

    public String getTitle() {
        return title;
    }

    public Integer getPriority() {
        return priority;
    }

    public Long getDueTimeMs() {
        return dueTimeMs;
    }
}
