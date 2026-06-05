package com.dingtalk.assistant.mq.redis;

import com.dingtalk.assistant.config.AssistantRedisProperties;
import com.dingtalk.assistant.config.MqProperties;
import com.dingtalk.assistant.model.InboundEvent;
import com.dingtalk.assistant.mq.InboundEventPublisher;
import com.dingtalk.assistant.mq.InboundEventSerde;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Map;

/**
 * Gateway → Agent：Redis Streams 入队（XADD），需 Redis 5.0+。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "assistant.mq.type", havingValue = "redis-stream")
public class RedisStreamInboundEventPublisher implements InboundEventPublisher {

    static final String FIELD_PAYLOAD = "payload";

    private final StringRedisTemplate redis;
    private final InboundEventSerde serde;
    private final MqProperties mq;
    private final String streamKey;

    public RedisStreamInboundEventPublisher(StringRedisTemplate redis, InboundEventSerde serde,
                                            MqProperties mq, AssistantRedisProperties redisProps) {
        this.redis = redis;
        this.serde = serde;
        this.mq = mq;
        this.streamKey = RedisMqKeys.streamKey(redisProps, mq);
        log.info("Redis Stream publisher: stream={}", streamKey);
    }

    /** XADD 单字段 payload=JSON，返回 stream entry id。 */
    @Override
    public void publish(InboundEvent event) {
        String json = serde.toJson(event);
        Map<String, String> fields = Collections.singletonMap(FIELD_PAYLOAD, json);
        RecordId id = redis.opsForStream().add(streamKey, fields);
        log.debug("Redis Stream XADD: stream={} id={} eventId={}", streamKey, id, event.eventId());
    }

    String streamKey() {
        return streamKey;
    }
}
