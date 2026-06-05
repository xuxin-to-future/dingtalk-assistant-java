package com.dingtalk.assistant.mq.rabbit;

import com.dingtalk.assistant.config.MqProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ 拓扑声明（Gateway 与 Agent 共享 common 配置）。
 * <pre>
 * dingtalk.inbound (topic)
 *   inbound.main     → dingtalk.inbound.main      (Agent 消费)
 *   delegate.customer→ dingtalk.delegate.customer (预留 P3)
 *   reply.outbound   → dingtalk.reply.outbound    (Gateway 消费)
 * </pre>
 */
@Slf4j
@Configuration
@ConditionalOnProperty(name = "assistant.mq.type", havingValue = "rabbitmq")
public class RabbitMqTopologyConfig {

    @Bean
    TopicExchange dingtalkInboundExchange(MqProperties mq) {
        log.info("RabbitMQ exchange: {}", mq.getRabbitExchange());
        return new TopicExchange(mq.getRabbitExchange(), true, false);
    }

    @Bean
    Queue inboundMainQueue(MqProperties mq) {
        return QueueBuilder.durable(mq.getRabbitQueue()).build();
    }

    @Bean
    Queue delegateCustomerQueue() {
        return QueueBuilder.durable("dingtalk.delegate.customer").build();
    }

    @Bean
    Queue replyOutboundQueue(MqProperties mq) {
        return QueueBuilder.durable(mq.getRabbitReplyQueue()).build();
    }

    @Bean
    Binding inboundMainBinding(Queue inboundMainQueue, TopicExchange dingtalkInboundExchange, MqProperties mq) {
        String key = RabbitMqRouting.routingKey(mq);
        log.info("RabbitMQ inbound binding: queue={} key={}", mq.getRabbitQueue(), key);
        return BindingBuilder.bind(inboundMainQueue).to(dingtalkInboundExchange).with(key);
    }

    @Bean
    Binding delegateCustomerBinding(Queue delegateCustomerQueue, TopicExchange dingtalkInboundExchange) {
        return BindingBuilder.bind(delegateCustomerQueue).to(dingtalkInboundExchange).with("delegate.customer");
    }

    @Bean
    Binding replyOutboundBinding(Queue replyOutboundQueue, TopicExchange dingtalkInboundExchange, MqProperties mq) {
        log.info("RabbitMQ reply binding: queue={} key={}", mq.getRabbitReplyQueue(), mq.getRabbitReplyRoutingKey());
        return BindingBuilder.bind(replyOutboundQueue).to(dingtalkInboundExchange).with(mq.getRabbitReplyRoutingKey());
    }
}
