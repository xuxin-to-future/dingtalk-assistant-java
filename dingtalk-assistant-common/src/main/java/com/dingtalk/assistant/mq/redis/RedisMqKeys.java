package com.dingtalk.assistant.mq.redis;

import com.dingtalk.assistant.config.AssistantRedisProperties;
import com.dingtalk.assistant.config.MqProperties;

final class RedisMqKeys {

    private RedisMqKeys() {
    }

    /** Redis 5+ Streams */
    static String streamKey(AssistantRedisProperties redis, MqProperties mq) {
        return redis.getKeyPrefix() + ":stream:" + mq.getInboundStreamKey();
    }

    /** Redis 2.x+ List queue (LPUSH / BRPOP) */
    static String listKey(AssistantRedisProperties redis, MqProperties mq) {
        return redis.getKeyPrefix() + ":list:" + mq.getInboundStreamKey();
    }
}
