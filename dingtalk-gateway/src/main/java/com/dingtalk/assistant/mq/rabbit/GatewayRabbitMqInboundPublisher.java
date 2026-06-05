package com.dingtalk.assistant.mq.rabbit;

import com.dingtalk.assistant.config.MqProperties;
import com.dingtalk.assistant.model.InboundEvent;
import com.dingtalk.assistant.mq.InboundEventPublisher;
import com.dingtalk.assistant.mq.InboundEventSerde;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Gateway → Agent：将 {@link com.dingtalk.assistant.model.InboundEvent} 发布到
 * exchange {@code dingtalk.inbound}，routing key {@code inbound.main}。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "assistant.mq.type", havingValue = "rabbitmq")
public class GatewayRabbitMqInboundPublisher implements InboundEventPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final InboundEventSerde serde;
    private final MqProperties mq;

    public GatewayRabbitMqInboundPublisher(RabbitTemplate rabbitTemplate, InboundEventSerde serde,
                                           MqProperties mq) {
        this.rabbitTemplate = rabbitTemplate;
        this.serde = serde;
        this.mq = mq;
        log.info("Gateway RabbitMQ inbound publisher: exchange={} key={}",
            mq.getRabbitExchange(), RabbitMqRouting.routingKey(mq));
    }

    /** 序列化为 JSON 后发送到 RabbitMQ，由 Agent 进程消费。 */
    @Override
    public void publish(InboundEvent event) {
        rabbitTemplate.convertAndSend(
            mq.getRabbitExchange(),
            RabbitMqRouting.routingKey(mq),
            serde.toJson(event));
        log.debug("Published inbound: {}", event.eventId());
    }
}
