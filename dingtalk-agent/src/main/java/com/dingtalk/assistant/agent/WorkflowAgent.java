package com.dingtalk.assistant.agent;

import com.dingtalk.assistant.config.LlmProperties;
import com.dingtalk.assistant.dingtalk.DingTalkApiClient;
import com.dingtalk.assistant.model.*;
import com.dingtalk.assistant.store.AssistantStore;
import com.dingtalk.assistant.workflow.WorkflowDefinition;
import com.dingtalk.assistant.workflow.WorkflowEngine;
import com.dingtalk.assistant.workflow.WorkflowStep;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.*;

/**
 * 工作流 Agent：多轮交互卡片 + 可选 LLM 补充问答。
 * <p>由 {@link WorkflowEngine} 驱动步骤跳转，适用于 agent-layer 开启时的 WORKFLOW 类型。</p>
 */
@Slf4j
public class WorkflowAgent implements Agent {

    private final WorkflowEngine engine;
    private final AssistantStore store;
    private final DingTalkApiClient dingtalkClient;
    private final WebClient llmHttp;
    private final ObjectMapper json;
    private final String llmModel;
    private final String llmApiKey;

    private static final String WORKFLOW_LLM_PROMPT =
        "You are a helpful customer service assistant. " +
        "The user has a specific problem. Provide a concise, helpful response in Chinese. " +
        "Ask ONE clear follow-up question to gather more details about their issue.";

    public WorkflowAgent(WorkflowEngine engine, AssistantStore store,
                         DingTalkApiClient dingtalkClient, LlmProperties llmProps) {
        this.engine = engine;
        this.store = store;
        this.dingtalkClient = dingtalkClient;
        this.json = new ObjectMapper();
        this.llmModel = llmProps.getChat().getModel();
        this.llmApiKey = llmProps.getApiKey();
        this.llmHttp = WebClient.builder()
            .baseUrl(llmProps.getBaseUrl())
            .codecs(c -> c.defaultCodecs().maxInMemorySize(10_000_000))
            .build();
    }

    @Override
    public AgentResult run(InboundEvent event) {
        SessionState session = store.getOrCreateSession(event.sessionKey());

        // If user is in an active workflow AND sends text → try to parse as number choice
        String activeWorkflow = session.getActiveWorkflowId();
        if (activeWorkflow != null) {
            WorkflowDefinition def = engine.get(activeWorkflow);
            WorkflowStep currentStep = def != null ? def.getStep(session.getCurrentStepId()) : null;

            // Try to parse user input as a number choice
            int choice = parseNumberChoice(event.text());
            if (choice >= 1 && currentStep != null && choice <= currentStep.buttons().size()) {
                String buttonKey = currentStep.buttons().get(choice - 1).key();
                return handleNumberChoice(event, session, activeWorkflow, buttonKey);
            }

            // Try to match event.text() directly as a button key
            // (from interactive card callback via TOPIC_CARD)
            String matchedKey = matchButtonKey(currentStep, event.text());
            if (matchedKey != null) {
                return handleNumberChoice(event, session, activeWorkflow, matchedKey);
            }

            // If user types keywords like "重新开始" or "退出", reset workflow
            if (isResetCommand(event.text())) {
                session.setActiveWorkflowId(null);
                session.setCurrentStepId(null);
                return AgentResult.reply("已退出当前引导。有什么可以帮您的？");
            }

            // Default: redisplay current step with options
            return sendWorkflowCard(event, currentStep);
        }

        // Check if text triggers a workflow
        String triggeredId = engine.matchTrigger(event.text());
        if (triggeredId != null) {
            return startWorkflow(event, session, triggeredId);
        }

        // Fallback: LLM multi-turn response
        return llmMultiTurn(event, session);
    }

    // ---- workflow start / step transition ----

    private AgentResult startWorkflow(InboundEvent event, SessionState session, String workflowId) {
        WorkflowDefinition def = engine.get(workflowId);
        WorkflowStep step = def.getStep(def.entryStep());
        if (step == null) return AgentResult.reply("Workflow step not found");

        session.setActiveWorkflowId(workflowId);
        session.setCurrentStepId(step.stepId());

        String content = resolveContent(step, event.text());
        return sendWorkflowCard(event, step, content);
    }

    private AgentResult handleNumberChoice(InboundEvent event, SessionState session,
                                            String workflowId, String buttonKey) {
        WorkflowDefinition def = engine.get(workflowId);
        if (def == null) {
            session.setActiveWorkflowId(null);
            return AgentResult.reply("流程已过期，请重新描述您的问题。");
        }

        WorkflowStep nextStep = engine.resolveNext(def, session.getCurrentStepId(), buttonKey);
        if (nextStep == null) {
            WorkflowStep current = def.getStep(session.getCurrentStepId());
            return sendWorkflowCard(event, current, resolveContent(current, ""));
        }

        session.setCurrentStepId(nextStep.stepId());

        if (nextStep.terminal()) {
            session.setActiveWorkflowId(null);
            session.setCurrentStepId(null);
            String content = resolveContent(nextStep, "");
            return sendWorkflowCard(event, nextStep, content);
        }

        String content = resolveContent(nextStep, "");
        return sendWorkflowCard(event, nextStep, content);
    }

    // ---- render workflow card via streaming AI Card ----

    private AgentResult sendWorkflowCard(InboundEvent event, WorkflowStep step) {
        return sendWorkflowCard(event, step, resolveContent(step, ""));
    }

    private AgentResult sendWorkflowCard(InboundEvent event, WorkflowStep step, String content) {
        boolean isDirect = event.conversationType() == ConversationType.DIRECT;
        Map<String, String> target = new HashMap<>();
        if (isDirect) {
            target.put("type", "user");
            target.put("userId", event.senderStaffId());
        } else {
            target.put("type", "group");
            target.put("openConversationId", event.conversationId());
        }

        // Format content with numbered options in markdown (fallback)
        String formatted = formatCardContent(content, step.buttons());

        // Streaming AI Card with numbered options (interactive button template TBD)
        Map<String, Object> card = dingtalkClient.createAndDeliverCard(target, event.botClientId());
        if (card != null) {
            dingtalkClient.streamCard(card, formatted, true);
            log.info("AI Card fallback: step={} buttons={}", step.stepId(), step.buttons().size());
            return AgentResult.alreadyReplied(formatted);
        }

        // Fallback to plain text
        return AgentResult.reply(formatted);
    }

    private String formatCardContent(String content, List<CardButton> buttons) {
        StringBuilder sb = new StringBuilder(content);
        if (!buttons.isEmpty()) {
            sb.append("\n\n---\n\n");
            for (int i = 0; i < buttons.size(); i++) {
                sb.append("**").append(i + 1).append(".**  ")
                  .append(buttons.get(i).title()).append("\n\n");
            }
            sb.append("> 请回复数字选择");
        }
        return sb.toString();
    }

    // ---- LLM fallback for non-workflow messages ----

    private AgentResult llmMultiTurn(InboundEvent event, SessionState session) {
        try {
            Map<String, Object> body = buildLlmRequest(session.getMessages(), event.text());

            String response = llmHttp.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer " + llmApiKey)
                .header("Content-Type", "application/json")
                .bodyValue(body)
                .retrieve()
                .bodyToMono(String.class)
                .block();

            JsonNode node = json.readTree(response);
            JsonNode choices = node.get("choices");
            if (choices != null && choices.size() > 0) {
                JsonNode msg = choices.get(0).get("message");
                if (msg != null && msg.get("content") != null) {
                    String reply = msg.get("content").asText();
                    session.append("assistant", reply);
                    return AgentResult.reply(reply);
                }
            }
            return AgentResult.reply("LLM returned empty response");
        } catch (Exception e) {
            log.error("Workflow LLM error: {}", e.getMessage());
            return AgentResult.reply("请再描述一下您的问题，我会尽力帮您解决。");
        }
    }

    private Map<String, Object> buildLlmRequest(List<Map<String, String>> history, String userText) {
        List<Map<String, Object>> messages = new ArrayList<>();

        Map<String, Object> sysMsg = new HashMap<>();
        sysMsg.put("role", "system");
        sysMsg.put("content", WORKFLOW_LLM_PROMPT);
        messages.add(sysMsg);

        int start = Math.max(0, history.size() - 6);
        for (int i = start; i < history.size(); i++) {
            Map<String, String> h = history.get(i);
            Map<String, Object> m = new HashMap<>();
            m.put("role", h.get("role"));
            m.put("content", h.get("content"));
            messages.add(m);
        }

        Map<String, Object> userMsg = new HashMap<>();
        userMsg.put("role", "user");
        userMsg.put("content", userText);
        messages.add(userMsg);

        Map<String, Object> body = new HashMap<>();
        body.put("model", llmModel);
        body.put("messages", messages);
        body.put("temperature", 0.7);
        body.put("max_tokens", 1024);
        body.put("stream", false);
        return body;
    }

    // ---- helpers ----

    private String resolveContent(WorkflowStep step, String userText) {
        if (step.useLlm()) {
            return callLlmForContent(step.content(), userText);
        }
        return step.content();
    }

    private String callLlmForContent(String prompt, String userText) {
        try {
            Map<String, Object> body = buildLlmRequest(
                Collections.<Map<String, String>>emptyList(),
                prompt + "\n\nUser context: " + userText
            );
            String response = llmHttp.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer " + llmApiKey)
                .header("Content-Type", "application/json")
                .bodyValue(body)
                .retrieve()
                .bodyToMono(String.class)
                .block();
            JsonNode node = json.readTree(response);
            JsonNode choices = node.get("choices");
            if (choices != null && choices.size() > 0) {
                JsonNode msg = choices.get(0).get("message");
                if (msg != null && msg.get("content") != null) {
                    return msg.get("content").asText();
                }
            }
        } catch (Exception e) {
            log.warn("LLM content generation failed: {}", e.getMessage());
        }
        return prompt;
    }

    /** Parse "1", "2", "选1", "第一个" etc. into int, or -1 if not a number choice. */
    private int parseNumberChoice(String text) {
        if (text == null) return -1;
        String t = text.trim();

        // Direct number: "1", "2", "3"
        if (t.matches("\\d+")) {
            return Integer.parseInt(t);
        }
        // Chinese numbers: "一", "二", "三"... → 1,2,3
        String cn = "一二三四五六七八九十";
        if (t.length() == 1 && cn.contains(t)) {
            return cn.indexOf(t) + 1;
        }
        // Pattern: "选1", "第1个", "1."
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)").matcher(t);
        if (m.find()) {
            return Integer.parseInt(m.group(1));
        }
        return -1;
    }

    /** Match user input text against a step's button keys. Returns the key or null. */
    private String matchButtonKey(WorkflowStep step, String text) {
        if (step == null || text == null) return null;
        String t = text.trim();
        for (com.dingtalk.assistant.model.CardButton btn : step.buttons()) {
            if (btn.key().equalsIgnoreCase(t)) {
                return btn.key();
            }
        }
        return null;
    }

    private boolean isResetCommand(String text) {
        if (text == null) return false;
        String t = text.trim().toLowerCase();
        return t.equals("退出") || t.equals("重新开始") || t.equals("取消")
            || t.equals("reset") || t.equals("quit") || t.equals("exit")
            || t.equals("/new") || t.equals("/reset");
    }
}
