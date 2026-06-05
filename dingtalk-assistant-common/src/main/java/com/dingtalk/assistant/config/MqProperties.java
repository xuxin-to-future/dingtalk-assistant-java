package com.dingtalk.assistant.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Inbound MQ settings. Use {@code redis-stream} now; {@code rabbitmq} reserved for later.
 */
@Data
@Component
@ConfigurationProperties(prefix = "assistant.mq")
public class MqProperties {

    /**
     * rabbitmq — 推荐本地/生产（需先启动 RabbitMQ）<br>
     * redis-list — Redis 2.x+ 无 Streams<br>
     * redis-stream — Redis 5.0+<br>
     * memory — offline demo
     */
    private String type = "rabbitmq";

    /** 逻辑名；Rabbit routing key / Redis list&stream 后缀 */
    private String inboundStreamKey = "inbound.main";

    /** Topic exchange */
    private String rabbitExchange = "dingtalk.inbound";

    /** Main Agent 消费队列 */
    private String rabbitQueue = "dingtalk.inbound.main";

    /** 默认与 inboundStreamKey 一致，可在 yml 覆盖 */
    private String rabbitRoutingKey = "inbound.main";

    private String rabbitReplyExchange = "dingtalk.inbound";

    private String rabbitReplyQueue = "dingtalk.reply.outbound";

    private String rabbitReplyRoutingKey = "reply.outbound";

    private String consumerGroup = "agent-main";

    /** Unique per consumer instance (Pod hostname recommended in K8s) */
    private String consumerName = "agent-local-1";

    private long readBlockMs = 2000;

    /** Approximate MAXLEN on XADD (~) */
    private long streamMaxLen = 10000;
}
