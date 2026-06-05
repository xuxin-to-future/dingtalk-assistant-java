package com.dingtalk.assistant.gateway;

import com.dingtalk.assistant.model.InboundEvent;
import com.dingtalk.assistant.model.MessageStatus;
import com.dingtalk.assistant.mq.InboundEventPublisher;
import com.dingtalk.assistant.mq.InboundEventSerde;
import com.dingtalk.assistant.store.AssistantStore;
import com.dingtalk.assistant.store.mysql.MessageStateMysqlService;
import com.dingtalk.assistant.store.mysql.OutboxMysqlService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 入站 Outbox 双路径派发（架构：先落库 → 即时 publish → 成功后占 Redis 幂等键）。
 */
@Slf4j
@Service
public class InboundOutboxDispatchService {

    private final InboundEventPublisher inboundPublisher;
    private final InboundEventSerde serde;
    private final AssistantStore store;
    private final ReplyEnhancements replyEnhancements;

    @Autowired(required = false)
    private MessageStateMysqlService messageStateService;

    @Autowired(required = false)
    private OutboxMysqlService outboxService;

    public InboundOutboxDispatchService(InboundEventPublisher inboundPublisher,
                                        InboundEventSerde serde,
                                        AssistantStore store,
                                        ReplyEnhancements replyEnhancements) {
        this.inboundPublisher = inboundPublisher;
        this.serde = serde;
        this.store = store;
        this.replyEnhancements = replyEnhancements;
    }

    public boolean dispatch(InboundEvent event, String inboundKey) {
        String eventId = event.eventId();

        if (outboxService == null) {
            return dispatchWithoutOutbox(event, inboundKey);
        }

        if (outboxService.isSent(eventId)) {
            store.claimInbound(inboundKey);
            recordStatus(event, MessageStatus.DUPLICATE, "outbox already SENT");
            log.info("Skip duplicate (outbox SENT): {}", eventId);
            return false;
        }

        recordStatus(event, MessageStatus.QUEUED, null);
        outboxService.insertPending(eventId, serde.toJson(event));
        replyEnhancements.begin(event);

        if (tryPublish(event)) {
            onPublishSuccess(event, inboundKey);
            return true;
        }

        log.warn("Inbound publish deferred to outbox relay: {}", eventId);
        return false;
    }

    public boolean relayPublish(String eventId, String payloadJson, String inboundKey) {
        if (outboxService != null && outboxService.isSent(eventId)) {
            if (inboundKey != null) {
                store.claimInbound(inboundKey);
            }
            return true;
        }
        try {
            InboundEvent event = serde.fromJson(payloadJson);
            if (tryPublish(event)) {
                onPublishSuccess(event, inboundKey);
                return true;
            }
            if (outboxService != null) {
                outboxService.incrementRetry(eventId, "relay publish failed");
            }
            return false;
        } catch (Exception e) {
            if (outboxService != null) {
                outboxService.incrementRetry(eventId, e.getMessage());
            }
            log.error("Outbox relay failed: {}", eventId, e);
            return false;
        }
    }

    private void onPublishSuccess(InboundEvent event, String inboundKey) {
        if (outboxService != null) {
            outboxService.markSent(event.eventId());
        }
        if (inboundKey != null) {
            store.claimInbound(inboundKey);
        }
        recordStatus(event, MessageStatus.QUEUED, null);
        log.info("Inbound dispatched: {}", event.eventId());
    }

    private boolean dispatchWithoutOutbox(InboundEvent event, String inboundKey) {
        if (!store.claimInbound(inboundKey)) {
            store.setMessageStatus(event.eventId(), MessageStatus.DUPLICATE);
            log.info("Duplicate message dropped: {}", inboundKey);
            return false;
        }
        recordStatus(event, MessageStatus.QUEUED, null);
        replyEnhancements.begin(event);
        if (tryPublish(event)) {
            log.info("Inbound dispatched (no outbox): {}", event.eventId());
            return true;
        }
        store.setMessageStatus(event.eventId(), MessageStatus.FAILED);
        return false;
    }

    private boolean tryPublish(InboundEvent event) {
        try {
            inboundPublisher.publish(event);
            return true;
        } catch (Exception e) {
            log.error("MQ publish failed eventId={}: {}", event.eventId(), e.getMessage());
            return false;
        }
    }

    private void recordStatus(InboundEvent event, MessageStatus status, String error) {
        store.setMessageStatus(event.eventId(), status);
        if (messageStateService != null) {
            messageStateService.upsert(
                event.eventId(), event.botClientId(), event.msgId(),
                event.sessionKey(), status, error
            );
        }
    }

    public static String inboundKey(InboundEvent event) {
        return "inbound:business:" + event.botClientId() + ":" + event.msgId();
    }

    public static String inboundKey(String botClientId, String msgId) {
        return "inbound:business:" + botClientId + ":" + msgId;
    }
}
