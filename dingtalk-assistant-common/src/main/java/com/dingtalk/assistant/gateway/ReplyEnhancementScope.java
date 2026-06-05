package com.dingtalk.assistant.gateway;

import com.dingtalk.assistant.model.InboundEvent;
import lombok.Getter;

@Getter
public class ReplyEnhancementScope {
    private final InboundEvent event;
    private boolean emotionAdded;

    public ReplyEnhancementScope(InboundEvent event) {
        this.event = event;
    }

    public void markEmotionAdded() {
        this.emotionAdded = true;
    }
}
