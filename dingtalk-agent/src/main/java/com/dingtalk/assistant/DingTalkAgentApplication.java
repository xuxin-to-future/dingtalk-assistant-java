package com.dingtalk.assistant;

import com.dingtalk.assistant.config.AssistantProperties;
import com.dingtalk.assistant.config.LlmProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import javax.annotation.PostConstruct;

/**
 * 推理层进程入口：消费 RabbitMQ 入站队列，执行 ModelChat/待办/dws，
 * 通过 ReplyCommand 将文本/排队 ACK/撤表情 发回 Gateway。
 */
@Slf4j
@SpringBootApplication(scanBasePackages = "com.dingtalk.assistant")
@RequiredArgsConstructor
public class DingTalkAgentApplication {

    private final AssistantProperties assistantProps;
    private final LlmProperties llmProps;

    public static void main(String[] args) {
        SpringApplication.run(DingTalkAgentApplication.class, args);
    }

    @PostConstruct
    void banner() {
        log.info("DingTalk Agent started (RabbitMQ inbound consumer + reply publisher), model={}",
            llmProps.isConfigured() ? llmProps.getChat().getModel() : "not configured");
        log.info("agent-layer-enabled={} defaultAgent={}",
            assistantProps.isAgentLayerEnabled(), assistantProps.getDefaultAgentId());
    }
}
