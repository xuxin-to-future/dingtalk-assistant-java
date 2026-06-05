package com.dingtalk.assistant.store.mysql.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 消息状态台账表 {@code message_state}。
 */
@Data
@TableName("message_state")
public class MessageStateEntity {

    @TableId(value = "event_id", type = IdType.INPUT)
    private String eventId;

    private String botClientId;
    private String msgId;
    private String sessionKey;
    private String status;
    private String errorMessage;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
