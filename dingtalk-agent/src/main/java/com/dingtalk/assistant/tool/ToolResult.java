package com.dingtalk.assistant.tool;

import java.util.Map;

public final class ToolResult {
    private final boolean success;
    private final Map<String, Object> data;
    private final String error;

    public ToolResult(boolean success, Map<String, Object> data, String error) {
        this.success = success;
        this.data = data;
        this.error = error;
    }

    public static ToolResult ok(Map<String, Object> data) {
        return new ToolResult(true, data, null);
    }

    public boolean success() { return success; }
    public Map<String, Object> data() { return data; }
    public String error() { return error; }
}
