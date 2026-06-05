package com.dingtalk.assistant.mq;

import com.dingtalk.assistant.model.InboundEvent;

/**
 * Gateway → Agent 入站解耦。
 * 实现：RabbitMQ（推荐）、redis-list / redis-stream、memory（demo）。
 */
public interface InboundEventPublisher {

    /** 将 Gateway 处理后的 InboundEvent 投递到消息队列。 */
    void publish(InboundEvent event);
}
