package com.dingtalk.assistant.mq.redis;

import com.dingtalk.assistant.config.AssistantRedisProperties;
import com.dingtalk.assistant.config.MqProperties;
import com.dingtalk.assistant.model.InboundEvent;
import com.dingtalk.assistant.mq.InboundEventPublisher;
import com.dingtalk.assistant.mq.InboundEventSerde;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Gateway → Agent：Redis List 入队（LPUSH），兼容 Redis 3.x/4.x。
 * <p>Agent 侧需配套 BRPOP 消费者（未拆到本 demo 时可用 RabbitMQ）。</p>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "assistant.mq.type", havingValue = "redis-list")
public class RedisListInboundEventPublisher implements InboundEventPublisher {

    private final StringRedisTemplate redis;
    private final InboundEventSerde serde;
    private final String listKey;

    public RedisListInboundEventPublisher(StringRedisTemplate redis, InboundEventSerde serde,
                                          MqProperties mq, AssistantRedisProperties redisProps) {
        this.redis = redis;
        this.serde = serde;
        this.listKey = RedisMqKeys.listKey(redisProps, mq);
        log.info("Redis List MQ publisher: list={}", listKey);
    }

    /** LPUSH JSON 到 Redis List，左侧入队供 Agent BRPOP。 */
    @Override
    public void publish(InboundEvent event) {
        String json = serde.toJson(event);
        redis.opsForList().leftPush(listKey, json);
        log.debug("Redis List LPUSH: list={} eventId={}", listKey, event.eventId());
    }

    String listKey() {
        return listKey;
    }
}
