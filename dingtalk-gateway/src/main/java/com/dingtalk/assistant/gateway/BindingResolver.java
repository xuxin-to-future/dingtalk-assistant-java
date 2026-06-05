package com.dingtalk.assistant.gateway;

import com.dingtalk.assistant.config.AssistantProperties;
import com.dingtalk.assistant.model.AgentType;
import com.dingtalk.assistant.model.ConversationType;
import com.dingtalk.assistant.model.RouteDecision;
import org.springframework.stereotype.Component;

/**
 * Layer-0 绑定（架构 §3.1）：不做 LLM/关键词意图路由。
 * <p>demo 模式固定 {@link com.dingtalk.assistant.model.AgentType#MODEL_CHAT}；
 * 开启 agent-layer 时路由到 MAIN_ORCHESTRATOR（尚未实现）。</p>
 */
@Component
public class BindingResolver {

    private final AssistantProperties assistantProps;

    public BindingResolver(AssistantProperties assistantProps) {
        this.assistantProps = assistantProps;
    }

    /**
     * 根据账号与 demo/agent-layer 配置返回 agentId + agentType。
     * 后续可在此扩展 VIP 群、多机器人硬绑定。
     */
    public RouteDecision resolve(String accountId, ConversationType conversationType,
                                 String conversationId, String peerId) {
        String agentId = assistantProps.getDefaultAgentId();
        if (assistantProps.isDemoMode() || !assistantProps.isAgentLayerEnabled()) {
            return new RouteDecision(agentId, AgentType.MODEL_CHAT);
        }
        return new RouteDecision(agentId, AgentType.MAIN_ORCHESTRATOR);
    }
}
