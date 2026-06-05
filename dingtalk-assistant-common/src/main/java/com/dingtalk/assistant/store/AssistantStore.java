package com.dingtalk.assistant.store;

import com.dingtalk.assistant.model.MessageStatus;
import com.dingtalk.assistant.model.SessionState;

/**
 * 会话与幂等存储抽象（架构 §3.8）。
 * <p>生产环境用 Redis；未配置 Redis 时降级为内存实现。</p>
 */
public interface AssistantStore {

    /**
     * 入站幂等（SETNX 语义）。
     *
     * @return true 表示本 Pod 应处理该消息；false 表示重复投递应丢弃
     */
    boolean claimInbound(String key);

    /**
     * 出站回复幂等（SETNX 语义）。
     *
     * @return true 表示应发送回复；false 表示 MQ 重投导致重复，应跳过
     */
    boolean claimReply(String key);

    /** 按 sessionKey 读取或新建会话（含消息历史、工作流状态等）。 */
    SessionState getOrCreateSession(String sessionKey);

    /** 持久化会话到 Redis/内存。 */
    void saveSession(SessionState session);

    /** 记录单条入站事件的处理状态（QUEUED → PROCESSING → REPLIED 等）。 */
    void setMessageStatus(String eventId, MessageStatus status);

    /** 查询事件状态，用于 Agent 侧 MQ 重投幂等。 */
    MessageStatus getMessageStatus(String eventId);

    /** 跨实例：该 session 是否正被其他 Agent 实例处理（用于排队 ACK）。 */
    boolean isSessionProcessing(String sessionKey);

    /**
     * 尝试占用 session 处理锁。
     *
     * @return false 表示其他实例已占用
     */
    boolean tryStartSessionProcessing(String sessionKey);

    /** 释放 session 处理锁。 */
    void endSessionProcessing(String sessionKey);
}
