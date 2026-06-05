package com.dingtalk.assistant.mq;

import com.dingtalk.assistant.model.InboundEvent;

/**
 * Agent 侧回复发布抽象；RabbitMQ 实现为 {@code AgentRabbitMqReplyPublisher}。
 */
public interface ReplyCommandPublisher {

    void publish(ReplyCommand command);

    /** 发布 TEXT_REPLY，由 Gateway 写 Session 并 webhook 发送。 */
    default void publishTextReply(InboundEvent event, String content) {
        publish(ReplyCommand.textReply(event, content));
    }

    /** 发布会话忙时的 QUEUE_BUSY_ACK。 */
    default void publishQueueBusy(InboundEvent event) {
        publish(ReplyCommand.queueBusy(event));
    }

    /** AI Card 流式完成后发布 RECALL_EMOTION。 */
    default void publishRecallEmotion(InboundEvent event) {
        publish(ReplyCommand.recallEmotion(event));
    }
}
