package com.dingtalk.assistant.gateway;

import com.dingtalk.assistant.config.DingTalkProperties;
import com.dingtalk.assistant.dingtalk.DingTalkApiClient;
import com.dingtalk.assistant.model.ConversationType;
import com.dingtalk.assistant.model.InboundEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;

/**
 * 接入层回复增强（仅 Gateway 进程调用，或 Agent 通过 MQ 指令间接触发）。
 * <ul>
 *   <li>begin：思考表情 + 可选异步 ACK（{@code dingtalk.async-mode}，流式 AI Card 场景建议关闭）</li>
 *   <li>sendQueueBusyAck：同会话排队提示</li>
 *   <li>enhanceReply：空回复兜底、群聊 @ 前缀</li>
 *   <li>completeFromEvent：撤回思考表情</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReplyEnhancements {

    private static final String DIRECT_FALLBACK =
        "好的，已收到你的消息。若刚才没有给出完整回答，请再发一次或换个说法试试。";
    private static final String GROUP_FALLBACK =
        "已收到。群聊里请 @ 我后再提问，我会尽快回复。";

    private static final List<String> QUEUE_BUSY_ACK_PHRASES = Arrays.asList(
        "上一条还没结束，这条我已经记下，稍后按顺序继续处理。",
        "当前还在忙，你的新消息已经排队，上一条完成后我马上继续。",
        "我这边还在处理上一条，这条已加入队列，完成后继续处理。"
    );

    private final DingTalkApiClient dingtalkClient;
    private final DingTalkProperties props;
    private final Random random = new Random();

    /** 入队前调用：加思考表情并可选发「已收到」异步 ACK。 */
    public ReplyEnhancementScope begin(InboundEvent event) {
        ReplyEnhancementScope scope = new ReplyEnhancementScope(event);
        onMessageReceived(scope);
        return scope;
    }

    /** Agent 处理完成后由 Gateway 消费 RECALL_EMOTION / TEXT_REPLY 时调用。 */
    public void completeFromEvent(InboundEvent event) {
        if (!props.isEmotionEnabled() || !canUseEmotion(event)) {
            return;
        }
        try {
            dingtalkClient.recallEmotion(event.msgId(), event.conversationId(), event.botClientId());
        } catch (Exception e) {
            log.debug("Emotion recall failed: {}", e.getMessage());
        }
    }

    private void onMessageReceived(ReplyEnhancementScope scope) {
        InboundEvent event = scope.getEvent();
        if (props.isEmotionEnabled() && canUseEmotion(event)) {
            try {
                dingtalkClient.addEmotion(event.msgId(), event.conversationId(), event.botClientId());
                scope.markEmotionAdded();
            } catch (Exception e) {
                log.debug("Thinking emoji add failed: {}", e.getMessage());
            }
        }
        if (props.isAsyncMode()) {
            CompletableFuture.runAsync(() -> sendProactiveAck(event, props.getAckText()));
        }
    }

    /** 同 session 上一条仍在处理时，随机选一句排队话术主动回复。 */
    public void sendQueueBusyAck(InboundEvent event) {
        if (!props.isQueueBusyAckEnabled()) {
            return;
        }
        String phrase = QUEUE_BUSY_ACK_PHRASES.get(random.nextInt(QUEUE_BUSY_ACK_PHRASES.size()));
        CompletableFuture.runAsync(() -> sendProactiveAck(event, phrase));
    }

    /** Agent 返回正文后的文案增强（空内容兜底、群聊 @ 发送者）。 */
    public String enhanceReply(String text, InboundEvent event) {
        boolean isGroup = event.conversationType() == ConversationType.GROUP;
        if (text == null || text.trim().isEmpty()) {
            text = isGroup ? GROUP_FALLBACK : DIRECT_FALLBACK;
        }
        if (isGroup && event.senderStaffId() != null && !event.senderStaffId().isEmpty()) {
            text = "@" + event.senderStaffId() + " " + text;
        }
        return text;
    }

    private void sendProactiveAck(InboundEvent event, String text) {
        boolean isGroup = event.conversationType() == ConversationType.GROUP;
        Map<String, String> target = new HashMap<>();
        if (isGroup) {
            target.put("type", "group");
            target.put("openConversationId", event.conversationId());
        } else {
            target.put("type", "user");
            target.put("userId", event.senderStaffId());
        }
        dingtalkClient.sendProactiveText(target, text, event.botClientId());
    }

    private static boolean canUseEmotion(InboundEvent event) {
        return event.msgId() != null && !event.msgId().isEmpty()
            && event.conversationId() != null && !event.conversationId().isEmpty()
            && !event.msgId().startsWith("card-");
    }
}
