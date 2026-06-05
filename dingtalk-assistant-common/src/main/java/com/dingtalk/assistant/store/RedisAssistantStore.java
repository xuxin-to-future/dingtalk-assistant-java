package com.dingtalk.assistant.store;

import com.dingtalk.assistant.config.AssistantRedisProperties;
import com.dingtalk.assistant.model.MessageStatus;
import com.dingtalk.assistant.model.SessionState;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import com.dingtalk.assistant.store.mysql.MessageStateMysqlService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Redis 实现的会话与幂等存储。
 * <ul>
 *   <li>入站/回复幂等：SETNX + TTL</li>
 *   <li>热会话：JSON 序列化 SessionState</li>
 *   <li>跨实例处理锁：防止同 session 并发推理</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "spring.redis.host")
public class RedisAssistantStore implements AssistantStore {

    private static final String SUFFIX_INBOUND = ":idempotent:inbound:";
    private static final String SUFFIX_REPLY = ":idempotent:reply:";
    private static final String SUFFIX_SESSION = ":session:";
    private static final String SUFFIX_STATUS = ":msg:status:";
    private static final String SUFFIX_PROCESSING = ":session:processing:";

    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final AssistantRedisProperties props;
    private final String prefix;

    @Autowired(required = false)
    private MessageStateMysqlService messageStateMysql;

    public RedisAssistantStore(StringRedisTemplate redis, ObjectMapper json,
                               AssistantRedisProperties props) {
        this.redis = redis;
        this.json = json;
        this.props = props;
        this.prefix = props.getKeyPrefix();
        log.info("AssistantStore: Redis host configured, prefix={}", prefix);
    }

    /** 入站业务幂等：key 形如 inbound:business:{bot}:{msgId} */
    @Override
    public boolean claimInbound(String key) {
        return setIfAbsent(SUFFIX_INBOUND + key, props.getIdempotentTtlSeconds());
    }

    /** 出站回复幂等：key 形如 reply:{bot}:{msgId} */
    @Override
    public boolean claimReply(String key) {
        return setIfAbsent(SUFFIX_REPLY + key, props.getIdempotentTtlSeconds());
    }

    /** 读 Redis Session；不存在则创建空会话并写入。 */
    @Override
    public SessionState getOrCreateSession(String sessionKey) {
        String redisKey = prefix + SUFFIX_SESSION + sessionKey;
        try {
            String raw = redis.opsForValue().get(redisKey);
            if (raw != null && !raw.isEmpty()) {
                return json.readValue(raw, SessionState.class);
            }
        } catch (Exception e) {
            log.warn("Redis session read failed key={}: {}", sessionKey, e.getMessage());
        }
        SessionState created = new SessionState(sessionKey);
        saveSession(created);
        return created;
    }

    /** 写 Session JSON，带 session TTL。 */
    @Override
    public void saveSession(SessionState session) {
        if (session == null || session.getSessionKey() == null) {
            return;
        }
        String redisKey = prefix + SUFFIX_SESSION + session.getSessionKey();
        try {
            redis.opsForValue().set(redisKey, json.writeValueAsString(session),
                props.getSessionTtlSeconds(), TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("Redis session write failed key={}: {}", session.getSessionKey(), e.getMessage());
        }
    }

    @Override
    public void setMessageStatus(String eventId, MessageStatus status) {
        if (eventId == null || status == null) {
            return;
        }
        try {
            redis.opsForValue().set(prefix + SUFFIX_STATUS + eventId, status.name(),
                props.getIdempotentTtlSeconds(), TimeUnit.SECONDS);
        } catch (Exception e) {
            log.debug("Redis message status write failed: {}", e.getMessage());
        }
        if (messageStateMysql != null) {
            messageStateMysql.updateStatus(eventId, status, null);
        }
    }

    @Override
    public MessageStatus getMessageStatus(String eventId) {
        try {
            String val = redis.opsForValue().get(prefix + SUFFIX_STATUS + eventId);
            if (val != null) {
                return MessageStatus.valueOf(val);
            }
        } catch (Exception e) {
            log.debug("Redis message status read failed: {}", e.getMessage());
        }
        if (messageStateMysql != null) {
            return messageStateMysql.findStatus(eventId);
        }
        return null;
    }

    @Override
    public boolean isSessionProcessing(String sessionKey) {
        try {
            return Boolean.TRUE.equals(redis.hasKey(prefix + SUFFIX_PROCESSING + sessionKey));
        } catch (Exception e) {
            log.debug("Redis processing check failed: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public boolean tryStartSessionProcessing(String sessionKey) {
        return setIfAbsent(SUFFIX_PROCESSING + sessionKey, props.getProcessingTtlSeconds());
    }

    @Override
    public void endSessionProcessing(String sessionKey) {
        try {
            redis.delete(prefix + SUFFIX_PROCESSING + sessionKey);
        } catch (Exception e) {
            log.debug("Redis processing clear failed: {}", e.getMessage());
        }
    }

    /** Redis SETNX + 过期时间；异常时返回 true 避免误丢消息。 */
    private boolean setIfAbsent(String suffix, long ttlSeconds) {
        try {
            Boolean ok = redis.opsForValue().setIfAbsent(prefix + suffix, "1",
                ttlSeconds, TimeUnit.SECONDS);
            return Boolean.TRUE.equals(ok);
        } catch (Exception e) {
            log.error("Redis SETNX failed suffix={}: {}", suffix, e.getMessage());
            return true;
        }
    }
}
