package com.dingtalk.assistant.gateway;

import com.dingtalk.assistant.config.AssistantMysqlProperties;
import com.dingtalk.assistant.model.InboundEvent;
import com.dingtalk.assistant.mq.InboundEventSerde;
import com.dingtalk.assistant.store.mysql.OutboxMysqlService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Outbox 补发调度：扫描 {@code message_outbox} 中 PENDING 记录并重试 publish。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "assistant.mysql.enabled", havingValue = "true")
@ConditionalOnBean(OutboxMysqlService.class)
public class OutboxRelayScheduler {

    private final OutboxMysqlService outboxService;
    private final InboundOutboxDispatchService dispatchService;
    private final InboundEventSerde serde;
    private final AssistantMysqlProperties mysqlProps;

    @Scheduled(fixedDelayString = "${assistant.mysql.outbox-relay-interval-ms:1000}")
    public void relayPending() {
        for (OutboxMysqlService.PendingOutboxRow row : outboxService.findPendingForRelay()) {
            try {
                InboundEvent event = serde.fromJson(row.getPayloadJson());
                String inboundKey = InboundOutboxDispatchService.inboundKey(event);
                boolean ok = dispatchService.relayPublish(row.getEventId(), row.getPayloadJson(), inboundKey);
                if (!ok && row.getRetryCount() + 1 >= mysqlProps.getOutboxMaxRetries()) {
                    outboxService.markFailed(row.getEventId(), "max retries exceeded");
                    log.error("Outbox gave up after max retries: {}", row.getEventId());
                }
            } catch (Exception e) {
                outboxService.incrementRetry(row.getEventId(), e.getMessage());
                log.warn("Outbox relay row error eventId={}: {}", row.getEventId(), e.getMessage());
            }
        }
    }
}
