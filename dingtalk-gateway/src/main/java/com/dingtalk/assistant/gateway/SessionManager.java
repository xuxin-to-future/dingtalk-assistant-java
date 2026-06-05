package com.dingtalk.assistant.gateway;

import com.dingtalk.assistant.model.ConversationType;
import com.dingtalk.assistant.model.SessionState;
import com.dingtalk.assistant.store.AssistantStore;
import org.springframework.stereotype.Component;

/**
 * 会话键生成与 Redis Session 读写（Gateway 在入队前写入 user 消息）。
 */
@Component
public class SessionManager {
    private final AssistantStore store;

    public SessionManager(AssistantStore store) {
        this.store = store;
    }

    public void persist(SessionState session) {
        store.saveSession(session);
    }

    /** 格式：agent:{agentId}:dingtalk:{accountId}:{direct|group}:{peerId} */
    public String buildSessionKey(String agentId, String accountId,
                                   ConversationType type, String conversationId,
                                   String senderStaffId) {
        String peerId = type == ConversationType.DIRECT ? senderStaffId : conversationId;
        return "agent:" + agentId + ":dingtalk:" + accountId + ":" + type.getValue() + ":" + peerId;
    }

    public SessionState loadSession(String sessionKey) {
        return store.getOrCreateSession(sessionKey);
    }
}
