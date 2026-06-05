package com.dingtalk.assistant.mq.rabbit;

import com.dingtalk.assistant.config.MqProperties;

/**
 * RabbitMQ 入站 routing key 解析。
 */
public final class RabbitMqRouting {

    private RabbitMqRouting() {
    }

    /** 优先使用 rabbit-routing-key，否则回退 inbound-stream-key。 */
    public static String routingKey(MqProperties mq) {
        String key = mq.getRabbitRoutingKey();
        return key != null && !key.isEmpty() ? key : mq.getInboundStreamKey();
    }
}
