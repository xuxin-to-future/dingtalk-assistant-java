package com.dingtalk.assistant.mq.rabbit;

import com.dingtalk.assistant.agent.AgentService;
import com.dingtalk.assistant.model.InboundEvent;
import com.dingtalk.assistant.mq.InboundEventSerde;
import com.rabbitmq.client.Channel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 消费 Gateway 发布的入站队列 {@code dingtalk.inbound.main}，委托 {@link AgentService#process}。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "assistant.mq.type", havingValue = "rabbitmq")
public class AgentRabbitMqInboundConsumer {

    private final InboundEventSerde serde;
    private final AgentService agentService;

    /** 反序列化 InboundEvent 后调用 Agent；失败 nack 并 requeue。 */
    @RabbitListener(queues = "#{@inboundMainQueue.name}")
    public void onInbound(String body, Channel channel,
                          @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        // 1. 反序列化入站契约
        InboundEvent event;
        try {
            event = serde.fromJson(body);
        } catch (Exception e) {
            log.error("Invalid inbound payload: {}", e.getMessage());
            channel.basicReject(deliveryTag, false);
            return;
        }
        try {
            // 2. 会话锁 + ModelChat/待办/dws + 发 reply 队列
            agentService.process(event);
            // 3. 处理成功，手动 ack
            channel.basicAck(deliveryTag, false);
        } catch (Exception e) {
            // 4. 失败 requeue，待 DLQ 完善前可重试
            log.error("Agent process failed, requeue: {}", event.eventId(), e);
            channel.basicNack(deliveryTag, false, true);
        }
    }
}
