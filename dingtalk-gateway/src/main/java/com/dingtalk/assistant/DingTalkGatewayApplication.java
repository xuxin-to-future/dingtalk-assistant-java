package com.dingtalk.assistant;

import com.dingtalk.assistant.config.DingTalkProperties;
import com.dingtalk.assistant.dingtalk.DingTalkStreamClient;
import com.dingtalk.assistant.gateway.DingTalkGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

import javax.annotation.PostConstruct;

/**
 * 接入层进程入口：Stream 收消息 → DingTalkGateway → RabbitMQ 入站；
 * 同时监听 reply 队列执行出站回复。
 */
@Slf4j
@EnableScheduling
@SpringBootApplication(scanBasePackages = "com.dingtalk.assistant")
@RequiredArgsConstructor
public class DingTalkGatewayApplication {

    private final DingTalkProperties props;
    private final DingTalkStreamClient streamClient;
    private final DingTalkGateway gateway;

    public static void main(String[] args) {
        SpringApplication.run(DingTalkGatewayApplication.class, args);
    }

    /** 启动 Stream WebSocket，将机器人消息/卡片回调接到 Gateway。 */
    @PostConstruct
    void startStream() {
        // 1. 校验钉钉应用凭证
        if (props.getClientId() == null || props.getClientId().isEmpty()) {
            log.error("Configure dingtalk.client-id and dingtalk.client-secret");
            return;
        }
        // 2. 机器人文本消息 → Gateway 幂等/入队
        streamClient.setOnMessage(callback -> {
            try {
                gateway.handleStreamCallback(callback);
            } catch (Exception e) {
                log.error("Gateway handle error", e);
            }
        });
        // 3. 交互卡片按钮 → 与文本消息相同入队路径
        streamClient.setOnCardAction(card -> {
            try {
                gateway.handleCardAction(card, props.getAccountId());
            } catch (Exception e) {
                log.error("Card action error", e);
            }
        });
        // 4. 后台线程建连 Stream（不阻塞 Spring 启动）
        streamClient.start();
        log.info("DingTalk Gateway started (Stream + RabbitMQ inbound publish + reply consumer)");
    }
}
