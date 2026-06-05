package com.dingtalk.assistant.agent;

import com.dingtalk.assistant.model.AgentResult;
import com.dingtalk.assistant.model.InboundEvent;

/**
 * Agent 执行协议：消费 {@link InboundEvent}，返回 {@link AgentResult}。
 */
@FunctionalInterface
public interface Agent {

    /** 处理单条入站事件并生成回复结果（文本或已流式回复标记）。 */
    AgentResult run(InboundEvent event);
}
