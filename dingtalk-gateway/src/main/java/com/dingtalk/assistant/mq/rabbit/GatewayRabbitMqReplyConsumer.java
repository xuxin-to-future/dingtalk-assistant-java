package com.dingtalk.assistant.mq.rabbit;

import com.dingtalk.assistant.gateway.ReplyDispatcher;
import com.dingtalk.assistant.gateway.ReplyEnhancementScope;
import com.dingtalk.assistant.gateway.ReplyEnhancements;
import com.dingtalk.assistant.model.InboundEvent;
import com.dingtalk.assistant.model.SessionState;
import com.dingtalk.assistant.mq.ReplyCommand;
import com.dingtalk.assistant.mq.ReplyCommandSerde;
import com.dingtalk.assistant.store.AssistantStore;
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
 * Agent → Gateway：消费 {@code dingtalk.reply.outbound} 队列中的 {@link ReplyCommand}，
 * 执行 webhook 发送、排队 ACK、撤回思考表情。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "assistant.mq.type", havingValue = "rabbitmq")
public class GatewayRabbitMqReplyConsumer {

    private final ReplyCommandSerde serde;
    private final ReplyDispatcher replyDispatcher;
    private final ReplyEnhancements replyEnhancements;
    private final AssistantStore store;

    /** Rabbit 监听器入口：反序列化 → handle → ack/nack。 */
    @RabbitListener(queues = "#{@replyOutboundQueue.name}")
    public void onReply(String body, Channel channel,
                        @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        // 1. 反序列化 Agent 发来的回复指令
        ReplyCommand cmd;
        try {
            cmd = serde.fromJson(body);
        } catch (Exception e) {
            log.error("Invalid reply command: {}", e.getMessage());
            channel.basicReject(deliveryTag, false);
            return;
        }
        try {
            // 2. 按类型执行 webhook / 排队 ACK / 撤表情
            handle(cmd);
            channel.basicAck(deliveryTag, false);
        } catch (Exception e) {
            log.error("Reply command failed: type={} eventId={}", cmd.getType(), cmd.getEventId(), e);
            channel.basicNack(deliveryTag, false, true);
        }
    }

    /**
     * 按命令类型分发：
     * TEXT_REPLY → 写 Session assistant 轮次 + ReplyDispatcher；
     * QUEUE_BUSY_ACK → 排队话术；
     * RECALL_EMOTION → 仅撤回表情（AI Card 已在 Agent 侧发完）。
     */
    private void handle(ReplyCommand cmd) {
        InboundEvent event = toEvent(cmd);
        switch (cmd.getType()) {
            case TEXT_REPLY:
                if (cmd.getContent() != null && !cmd.getContent().isEmpty()) {
                    SessionState session = store.getOrCreateSession(cmd.getSessionKey());
                    session.append("assistant", cmd.getContent());
                    store.saveSession(session);
                }
                replyDispatcher.sendReply(cmd.getBotClientId(), cmd.getMsgId(),
                    cmd.getSessionWebhook(), cmd.getContent());
                replyEnhancements.completeFromEvent(event);
                break;
            case QUEUE_BUSY_ACK:
                replyEnhancements.sendQueueBusyAck(event);
                break;
            case RECALL_EMOTION:
                replyEnhancements.completeFromEvent(event);
                break;
            default:
                log.warn("Unknown reply command type: {}", cmd.getType());
        }
    }

    private static InboundEvent toEvent(ReplyCommand cmd) {
        return new InboundEvent(
            cmd.getEventId(), "", cmd.getBotClientId(), cmd.getMsgId(), "",
            cmd.getConversationId(), null, cmd.getSenderStaffId(), "",
            cmd.getSessionWebhook(), "", "", null, cmd.getSessionKey(), null
        );
    }
}
