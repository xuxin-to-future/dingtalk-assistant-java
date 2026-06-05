package com.dingtalk.assistant.mq.rabbit;

import com.dingtalk.assistant.config.MqProperties;
import com.dingtalk.assistant.mq.ReplyCommand;
import com.dingtalk.assistant.mq.ReplyCommandPublisher;
import com.dingtalk.assistant.mq.ReplyCommandSerde;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Agent → Gateway：将 {@link com.dingtalk.assistant.mq.ReplyCommand} 发到
 * reply exchange，routing key {@code reply.outbound}。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "assistant.mq.type", havingValue = "rabbitmq")
public class AgentRabbitMqReplyPublisher implements ReplyCommandPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final ReplyCommandSerde serde;
    private final MqProperties mq;

    public AgentRabbitMqReplyPublisher(RabbitTemplate rabbitTemplate, ReplyCommandSerde serde,
                                       MqProperties mq) {
        this.rabbitTemplate = rabbitTemplate;
        this.serde = serde;
        this.mq = mq;
        log.info("Agent RabbitMQ reply publisher: exchange={} key={}",
            mq.getRabbitReplyExchange(), mq.getRabbitReplyRoutingKey());
    }

    @Override
    public void publish(ReplyCommand command) {
        rabbitTemplate.convertAndSend(
            mq.getRabbitReplyExchange(),
            mq.getRabbitReplyRoutingKey(),
            serde.toJson(command));
        log.debug("Published reply command: type={} eventId={}", command.getType(), command.getEventId());
    }
}
