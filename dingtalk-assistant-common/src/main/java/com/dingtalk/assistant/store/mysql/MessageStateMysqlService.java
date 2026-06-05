package com.dingtalk.assistant.store.mysql;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.dingtalk.assistant.model.MessageStatus;
import com.dingtalk.assistant.store.mysql.entity.MessageStateEntity;
import com.dingtalk.assistant.store.mysql.mapper.MessageStateMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * {@code message_state} MyBatis-Plus 服务。
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "assistant.mysql.enabled", havingValue = "true")
public class MessageStateMysqlService extends ServiceImpl<MessageStateMapper, MessageStateEntity> {

    public MessageStateMysqlService() {
        log.info("MessageStateMysqlService enabled (MyBatis-Plus)");
    }

    /** 写入或更新完整消息状态（Gateway 入队）。 */
    public void upsert(String eventId, String botClientId, String msgId,
                       String sessionKey, MessageStatus status, String errorMessage) {
        if (eventId == null || status == null) {
            return;
        }
        MessageStateEntity row = getById(eventId);
        if (row == null) {
            row = new MessageStateEntity();
            row.setEventId(eventId);
            row.setBotClientId(nullToEmpty(botClientId));
            row.setMsgId(nullToEmpty(msgId));
            row.setSessionKey(truncate(sessionKey, 191));
            row.setStatus(status.name());
            row.setErrorMessage(errorMessage);
            save(row);
        } else {
            if (botClientId != null && !botClientId.isEmpty()) {
                row.setBotClientId(botClientId);
            }
            if (msgId != null && !msgId.isEmpty()) {
                row.setMsgId(msgId);
            }
            if (sessionKey != null && !sessionKey.isEmpty()) {
                row.setSessionKey(truncate(sessionKey, 191));
            }
            row.setStatus(status.name());
            row.setErrorMessage(errorMessage);
            updateById(row);
        }
    }

    /** Agent 侧仅更新状态。 */
    public void updateStatus(String eventId, MessageStatus status, String errorMessage) {
        if (eventId == null || status == null) {
            return;
        }
        MessageStateEntity row = getById(eventId);
        if (row == null) {
            upsert(eventId, "", "", "", status, errorMessage);
            return;
        }
        row.setStatus(status.name());
        row.setErrorMessage(errorMessage);
        updateById(row);
    }

    /** Redis 未命中时回查 MySQL。 */
    public MessageStatus findStatus(String eventId) {
        if (eventId == null) {
            return null;
        }
        try {
            MessageStateEntity row = getById(eventId);
            if (row == null || row.getStatus() == null) {
                return null;
            }
            return MessageStatus.valueOf(row.getStatus());
        } catch (Exception e) {
            log.debug("message_state read failed eventId={}: {}", eventId, e.getMessage());
            return null;
        }
    }

    private static String nullToEmpty(String s) {
        return s != null ? s : "";
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
