package com.dingtalk.assistant.store.mysql;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.dingtalk.assistant.config.AssistantMysqlProperties;
import com.dingtalk.assistant.store.mysql.entity.MessageOutboxEntity;
import com.dingtalk.assistant.store.mysql.mapper.MessageOutboxMapper;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.Collectors;

/**
 * {@code message_outbox} MyBatis-Plus 服务（Gateway Outbox 双路径）。
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "assistant.mysql.enabled", havingValue = "true")
public class OutboxMysqlService extends ServiceImpl<MessageOutboxMapper, MessageOutboxEntity> {

    private final AssistantMysqlProperties props;

    public OutboxMysqlService(AssistantMysqlProperties props) {
        this.props = props;
        log.info("OutboxMysqlService enabled (MyBatis-Plus)");
    }

    /** 插入 PENDING；已存在则忽略（幂等）。 */
    public void insertPending(String eventId, String payloadJson) {
        if (lambdaQuery().eq(MessageOutboxEntity::getEventId, eventId).count() > 0) {
            return;
        }
        MessageOutboxEntity row = new MessageOutboxEntity();
        row.setEventId(eventId);
        row.setPayload(payloadJson);
        row.setStatus("PENDING");
        row.setRetryCount(0);
        save(row);
    }

    public boolean isSent(String eventId) {
        MessageOutboxEntity row = lambdaQuery()
            .select(MessageOutboxEntity::getStatus)
            .eq(MessageOutboxEntity::getEventId, eventId)
            .one();
        return row != null && "SENT".equals(row.getStatus());
    }

    public void markSent(String eventId) {
        lambdaUpdate()
            .eq(MessageOutboxEntity::getEventId, eventId)
            .set(MessageOutboxEntity::getStatus, "SENT")
            .set(MessageOutboxEntity::getSentAt, LocalDateTime.now())
            .set(MessageOutboxEntity::getLastError, null)
            .update();
    }

    public void markFailed(String eventId, String error) {
        lambdaUpdate()
            .eq(MessageOutboxEntity::getEventId, eventId)
            .set(MessageOutboxEntity::getStatus, "FAILED")
            .set(MessageOutboxEntity::getLastError, truncate(error, 512))
            .setSql("retry_count = retry_count + 1")
            .update();
    }

    public void incrementRetry(String eventId, String error) {
        lambdaUpdate()
            .eq(MessageOutboxEntity::getEventId, eventId)
            .set(MessageOutboxEntity::getLastError, truncate(error, 512))
            .setSql("retry_count = retry_count + 1")
            .update();
    }

    /** 拉取待 Relay 补发的 PENDING 记录。 */
    public List<PendingOutboxRow> findPendingForRelay() {
        LocalDateTime cutoff = LocalDateTime.now().minus(props.getOutboxRelayGraceMs(), ChronoUnit.MILLIS);
        List<MessageOutboxEntity> rows = list(new LambdaQueryWrapper<MessageOutboxEntity>()
            .eq(MessageOutboxEntity::getStatus, "PENDING")
            .le(MessageOutboxEntity::getCreatedAt, cutoff)
            .lt(MessageOutboxEntity::getRetryCount, props.getOutboxMaxRetries())
            .orderByAsc(MessageOutboxEntity::getCreatedAt)
            .last("LIMIT " + props.getOutboxRelayBatchSize()));
        return rows.stream()
            .map(r -> new PendingOutboxRow(r.getEventId(), r.getPayload(), r.getRetryCount()))
            .collect(Collectors.toList());
    }

    @Value
    public static class PendingOutboxRow {
        String eventId;
        String payloadJson;
        int retryCount;
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
