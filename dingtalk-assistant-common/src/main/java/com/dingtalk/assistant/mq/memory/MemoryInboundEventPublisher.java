package com.dingtalk.assistant.mq.memory;

import com.dingtalk.assistant.model.InboundEvent;
import com.dingtalk.assistant.mq.InboundEventPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * 内存队列入站发布（单机 demo，{@code assistant.mq.type=memory}）。
 * <p>Agent 通过 {@link #take()} 阻塞取消息，配合 {@code AgentService#runOnce}。</p>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "assistant.mq.type", havingValue = "memory")
public class MemoryInboundEventPublisher implements InboundEventPublisher {

    private final BlockingQueue<InboundEvent> queue = new LinkedBlockingQueue<>();

    /** 非阻塞入队到 LinkedBlockingQueue。 */
    @Override
    public void publish(InboundEvent event) {
        queue.add(event);
        log.debug("Memory MQ publish: {}", event.eventId());
    }

    /** 阻塞取一条入站事件（demo 主循环使用）。 */
    public InboundEvent take() throws InterruptedException {
        return queue.take();
    }
}
