package com.dingtalk.assistant.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "assistant.redis")
public class AssistantRedisProperties {

    private String keyPrefix = "dingtalk:assistant";
    /** Inbound / reply idempotency TTL (seconds). */
    private long idempotentTtlSeconds = 86400;
    /** Hot session TTL (seconds). */
    private long sessionTtlSeconds = 604800;
    /** Per-session processing lock TTL (seconds). */
    private long processingTtlSeconds = 600;
}
