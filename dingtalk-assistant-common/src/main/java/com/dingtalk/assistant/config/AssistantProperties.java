package com.dingtalk.assistant.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Runtime mode aligned with 系统架构.md.
 * Demo: agent-layer disabled, configured LLM handles all inbound events.
 */
@Data
@Component
@ConfigurationProperties(prefix = "assistant")
public class AssistantProperties {

    /** CLI --demo only; production default uses LLM model chat. */
    private boolean demoMode = false;

    /**
     * When false, {@link com.dingtalk.assistant.chat.ModelChatService} is the sole consumer.
     * Set true when Main/Customer/Workflow agents are implemented.
     */
    private boolean agentLayerEnabled = false;

    /** Default binding target (architecture: main-orchestrator). */
    private String defaultAgentId = "main-orchestrator";
}
