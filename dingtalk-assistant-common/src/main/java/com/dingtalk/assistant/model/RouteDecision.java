package com.dingtalk.assistant.model;

/** Layer-0 binding result (agentId + consumer type), passed in InboundEvent. */
public final class RouteDecision {
    private final String agentId;
    private final AgentType agentType;

    public RouteDecision(String agentId, AgentType agentType) {
        this.agentId = agentId;
        this.agentType = agentType;
    }

    public String agentId() { return agentId; }
    public AgentType agentType() { return agentType; }
}
