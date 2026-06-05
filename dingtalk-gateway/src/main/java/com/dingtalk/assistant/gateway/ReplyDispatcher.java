package com.dingtalk.assistant.gateway;

import com.dingtalk.assistant.dingtalk.DingTalkApiClient;
import com.dingtalk.assistant.store.AssistantStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Gateway 侧唯一文本出站入口（架构：Reply Dispatcher）。
 * <p>通过 sessionWebhook 回复；Redis 回复幂等防止 MQ 重投重复发送。</p>
 */
@Slf4j
@Component
public class ReplyDispatcher {
    private final AssistantStore store;
    private final DingTalkApiClient dingtalkClient;

    public ReplyDispatcher(AssistantStore store, DingTalkApiClient dingtalkClient) {
        this.store = store;
        this.dingtalkClient = dingtalkClient;
    }

    /**
     * 发送最终文本回复。
     *
     * @return true 表示已发送或无需 webhook；false 表示重复回复被丢弃
     */
    public boolean sendReply(String botClientId, String msgId, String webhook, String content) {
        // 出站幂等：同一 msgId 只发一次
        String replyKey = "reply:" + botClientId + ":" + msgId;
        if (!store.claimReply(replyKey)) {
            log.warn("Duplicate reply dropped: {}", replyKey);
            return false;
        }

        if (webhook != null && webhook.startsWith("https://")) {
            boolean ok = dingtalkClient.sendTextByWebhook(webhook, content);
            log.info("Webhook reply: {} -> {}", msgId, ok ? "OK" : "FAILED");
            return ok;
        }

        log.info("Bot: {}", content);
        return true;
    }
}
