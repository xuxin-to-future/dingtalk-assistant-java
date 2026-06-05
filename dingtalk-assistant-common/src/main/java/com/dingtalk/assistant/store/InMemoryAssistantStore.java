package com.dingtalk.assistant.store;

import com.dingtalk.assistant.model.MessageStatus;
import com.dingtalk.assistant.model.SessionState;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存版存储（未配置 {@code spring.redis.host} 时启用）。
 * <p>仅适合本地单机 demo，多 Pod 无幂等与跨实例锁能力。</p>
 */
@Component
@ConditionalOnMissingBean(AssistantStore.class)
public class InMemoryAssistantStore implements AssistantStore {

    private final Set<String> idempotencyKeys = ConcurrentHashMap.newKeySet();
    private final Set<String> replyKeys = ConcurrentHashMap.newKeySet();
    private final Map<String, SessionState> sessions = new ConcurrentHashMap<>();
    private final Map<String, MessageStatus> messageStatus = new ConcurrentHashMap<>();
    private final Set<String> processingSessions = ConcurrentHashMap.newKeySet();

    @Override
    public boolean claimInbound(String key) {
        return idempotencyKeys.add(key);
    }

    @Override
    public boolean claimReply(String key) {
        return replyKeys.add(key);
    }

    @Override
    public SessionState getOrCreateSession(String sessionKey) {
        return sessions.computeIfAbsent(sessionKey, SessionState::new);
    }

    @Override
    public void saveSession(SessionState session) {
        sessions.put(session.getSessionKey(), session);
    }

    @Override
    public void setMessageStatus(String eventId, MessageStatus status) {
        messageStatus.put(eventId, status);
    }

    @Override
    public MessageStatus getMessageStatus(String eventId) {
        return messageStatus.get(eventId);
    }

    @Override
    public boolean isSessionProcessing(String sessionKey) {
        return processingSessions.contains(sessionKey);
    }

    @Override
    public boolean tryStartSessionProcessing(String sessionKey) {
        return processingSessions.add(sessionKey);
    }

    @Override
    public void endSessionProcessing(String sessionKey) {
        processingSessions.remove(sessionKey);
    }
}
