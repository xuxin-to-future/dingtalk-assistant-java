package com.dingtalk.assistant.todo;

/** Result of creating a DingTalk todo task. */
public final class TodoCreateResult {

    private final boolean success;
    private final String taskId;
    private final String message;

    private TodoCreateResult(boolean success, String taskId, String message) {
        this.success = success;
        this.taskId = taskId;
        this.message = message;
    }

    public static TodoCreateResult ok(String taskId, String message) {
        return new TodoCreateResult(true, taskId, message);
    }

    public static TodoCreateResult fail(String message) {
        return new TodoCreateResult(false, null, message);
    }

    public boolean isSuccess() {
        return success;
    }

    public String getTaskId() {
        return taskId;
    }

    public String getMessage() {
        return message;
    }
}
