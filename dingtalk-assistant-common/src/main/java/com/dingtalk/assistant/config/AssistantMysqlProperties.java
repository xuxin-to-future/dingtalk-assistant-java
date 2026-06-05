package com.dingtalk.assistant.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * MySQL 扩展配置（数据源 URL 仍用 spring.datasource.*）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "assistant.mysql")
public class AssistantMysqlProperties {

    /** 是否启用 MySQL 相关能力（Outbox / message_state 等，逐步落地） */
    private boolean enabled = true;

    /** 逻辑库名，与 spring.datasource.url 中库名一致 */
    private String database = "dingtalk_assistant";

    /** Outbox Relay 扫描间隔（毫秒） */
    private long outboxRelayIntervalMs = 1000;

    /** 创建后至少等待该时间才由 Relay 捞取（避免与即时 publish 争抢） */
    private long outboxRelayGraceMs = 500;

    /** 单次 Relay 批量大小 */
    private int outboxRelayBatchSize = 50;

    /** Outbox 最大重试次数，超过标 FAILED */
    private int outboxMaxRetries = 10;
}
