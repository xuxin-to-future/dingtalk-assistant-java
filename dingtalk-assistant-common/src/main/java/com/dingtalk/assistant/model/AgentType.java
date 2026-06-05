package com.dingtalk.assistant.model;

public enum AgentType {
    /** Demo / phase-1: configured LLM, no agent orchestration. */
    MODEL_CHAT("model_chat"),
    /** Future: Main Agent orchestrator (architecture §3.3). */
    MAIN_ORCHESTRATOR("main_orchestrator"),
    DIRECT_REPLY("direct_reply"),
    CUSTOMER_SERVICE("customer_service"),
    WORKFLOW("workflow");

    private final String value;

    AgentType(String value) { this.value = value; }

    public String getValue() { return value; }
}
