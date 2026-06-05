package com.dingtalk.assistant.store.mysql.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 入站 Outbox 表 {@code message_outbox}。
 */
@Data
@TableName("message_outbox")
public class MessageOutboxEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String eventId;
    private String payload;
    /** PENDING / SENT / FAILED */
    private String status;
    private Integer retryCount;
    private String lastError;
    private LocalDateTime createdAt;
    private LocalDateTime sentAt;
}
