package com.dingtalk.assistant.gateway;

import com.dingtalk.assistant.model.ConversationType;
import org.springframework.stereotype.Component;

/**
 * 入站策略：群聊必须 @ 机器人才处理，单聊一律放行。
 */
@Component
public class PolicyEngine {

    /** @param isInAtList 群聊回调中的 isInAtList 字段 */
    public boolean allowMessage(ConversationType type, boolean isInAtList) {
        if (type == ConversationType.GROUP) {
            return isInAtList;
        }
        return true;
    }
}
