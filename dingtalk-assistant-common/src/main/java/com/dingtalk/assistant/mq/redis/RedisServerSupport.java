package com.dingtalk.assistant.mq.redis;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Properties;

/**
 * Detects whether the connected Redis supports Streams (5.0+).
 */
@Slf4j
@Component
public class RedisServerSupport {

    private final StringRedisTemplate redis;
    private volatile Boolean streamsSupported;

    public RedisServerSupport(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public boolean supportsStreams() {
        if (streamsSupported != null) {
            return streamsSupported;
        }
        synchronized (this) {
            if (streamsSupported != null) {
                return streamsSupported;
            }
            streamsSupported = detectStreams();
            return streamsSupported;
        }
    }

    public String redisVersion() {
        try {
            Properties info = redis.getRequiredConnectionFactory()
                .getConnection()
                .info("server");
            if (info != null) {
                return info.getProperty("redis_version", "unknown");
            }
        } catch (Exception e) {
            log.debug("Redis INFO failed: {}", e.getMessage());
        }
        return "unknown";
    }

    private boolean detectStreams() {
        String version = redisVersion();
        log.info("Redis server version: {}", version);
        if (version != null && !"unknown".equals(version)) {
            try {
                String major = version.split("\\.")[0];
                if (Integer.parseInt(major) < 5) {
                    log.warn("Redis {} does not support Streams (need 5.0+). Use assistant.mq.type=redis-list", version);
                    return false;
                }
            } catch (Exception ignored) {
            }
        }
        return true;
    }
}
