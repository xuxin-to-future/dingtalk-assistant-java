package com.dingtalk.assistant.agent;

import com.dingtalk.assistant.config.DingTalkProperties;
import com.dingtalk.assistant.config.LlmProperties;
import com.dingtalk.assistant.dingtalk.DingTalkApiClient;
import com.dingtalk.assistant.dws.DwsCliClient;
import com.dingtalk.assistant.dws.DwsContextBuilder;
import com.dingtalk.assistant.model.AgentResult;
import com.dingtalk.assistant.model.ConversationType;
import com.dingtalk.assistant.model.InboundEvent;
import com.dingtalk.assistant.model.SessionState;
import com.dingtalk.assistant.store.AssistantStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 大模型 Agent：通过 OpenAI 兼容 API 流式生成，并写入钉钉 AI Card。
 * <p>注意：AI Card 在 Agent 进程内直连钉钉 API；完成后 AgentService 发 RECALL_EMOTION 给 Gateway。</p>
 */
@Slf4j
public class LlmStreamAgent implements Agent {

    private static final String SYSTEM_PROMPT =
        "You are a helpful AI assistant inside a DingTalk robot.\n" +
        "Help users with questions, calculations, writing, translation, and more.\n" +
        "Reply in the user's language. Keep responses concise. Use markdown when helpful.\n" +
        "To create a DingTalk todo, users can say: 创建待办：标题内容";

    private final WebClient http;
    private final ObjectMapper json;
    private final DingTalkApiClient dingtalkClient;
    private final AssistantStore store;
    private final String model;
    private final String apiKey;
    private final DingTalkProperties dingtalkProps;
    private final DwsCliClient dwsCli;

    public LlmStreamAgent(LlmProperties llmProps, DingTalkProperties dingtalkProps,
                            DwsCliClient dwsCli, DingTalkApiClient dingtalkClient, AssistantStore store) {
        this.dingtalkProps = dingtalkProps;
        this.dwsCli = dwsCli;
        this.dingtalkClient = dingtalkClient;
        this.store = store;
        this.model = llmProps.getChat().getModel();
        this.apiKey = llmProps.getApiKey();
        this.json = new ObjectMapper();
        this.http = WebClient.builder()
            .baseUrl(llmProps.getBaseUrl())
            .codecs(c -> c.defaultCodecs().maxInMemorySize(10_000_000))
            .build();
    }

    /**
     * 主流程：创建并投递 AI Card → SSE 流式调用 LLM → 增量更新卡片 → 标记 alreadyReplied。
     */
    @Override
    public AgentResult run(InboundEvent event) {
        boolean isDirect = event.conversationType() == ConversationType.DIRECT;
        Map<String, String> target;
        if (isDirect) {
            target = new HashMap<>();
            target.put("type", "user");
            target.put("userId", event.senderStaffId());
        } else {
            target = new HashMap<>();
            target.put("type", "group");
            target.put("openConversationId", event.conversationId());
        }

        // 1. 创建并投递 AI Card（单聊/群聊 target 不同）
        Map<String, Object> card = dingtalkClient.createAndDeliverCard(target, event.botClientId());
        if (card == null) {
            log.warn("AI Card creation failed, falling back to text");
            return fallback(event);
        }

        // 2. 流式请求 LLM，按 chunk 更新卡片内容
        String fullResponse = streamLlm(event, card);
        return AgentResult.alreadyReplied(fullResponse);
    }

    /** 解析 SSE 行，每约 10 个 token 刷新一次 AI Card，结束时 streamCard(..., finished=true)。 */
    private String streamLlm(InboundEvent event, Map<String, Object> card) {
        StringBuilder sb = new StringBuilder();

        try {
            Map<String, Object> requestBody = buildChatRequest(event, true);

            // Use bodyToMono to get the full SSE body, then parse line-by-line.
            // bodyToFlux can buffer/coalesce chunks in ways that break line-level
            // SSE parsing.  Fetching the whole body is reliable for parsing and
            // still allows progressive AI Card updates as we walk the lines.
            String sseBody = http.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .bodyValue(requestBody)
                .retrieve()
                .bodyToMono(String.class)
                .block();

            if (sseBody == null || sseBody.isEmpty()) {
                log.warn("LLM returned empty response body");
                dingtalkClient.streamCard(card, "(empty response)", true);
                return "";
            }

            log.debug("SSE raw body length: {} chars, starts with: {}",
                sseBody.length(),
                sseBody.substring(0, Math.min(200, sseBody.length())));

            // Parse SSE lines
            int chunkCount = 0;
            String lastUpdate = "";
            String[] lines = sseBody.split("\r?\n");

            for (String rawLine : lines) {
                String line = rawLine.trim();
                if (line.isEmpty()) continue;

                // Handle both "data: " and "data:" (DeepSeek may omit the space)
                String data;
                if (line.startsWith("data: ")) {
                    data = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    data = line.substring(5).trim();
                } else {
                    continue;
                }

                if ("[DONE]".equals(data) || data.isEmpty()) continue;

                try {
                    JsonNode node = json.readTree(data);
                    JsonNode choices = node.get("choices");
                    if (choices != null && choices.size() > 0) {
                        JsonNode delta = choices.get(0).get("delta");
                        if (delta != null) {
                            JsonNode content = delta.get("content");
                            if (content != null && !content.isNull() && !content.asText().isEmpty()) {
                                sb.append(content.asText());
                                chunkCount++;
                                if (chunkCount % 10 == 0 && !sb.toString().equals(lastUpdate)) {
                                    lastUpdate = sb.toString();
                                    dingtalkClient.streamCard(card, sb.toString(), false);
                                }
                            }
                        }
                    }
                } catch (Exception e) {
                    log.debug("SSE JSON parse failed for data=[{}]: {}",
                        data.length() > 80 ? data.substring(0, 80) + "..." : data,
                        e.getMessage());
                }
            }

            // Final update
            dingtalkClient.streamCard(card, sb.toString(), true);
            log.info("LLM streaming complete: {} chunks, {} chars", chunkCount, sb.length());

        } catch (Exception e) {
            log.error("LLM streaming error: {}", e.getMessage());
            try {
                dingtalkClient.streamCard(card, "> Error: " + e.getMessage(), true);
            } catch (Exception ignored) {}
            return "Error: " + e.getMessage();
        }
        return sb.toString();
    }

    /** AI Card 失败时：非流式一次请求，返回普通文本由 Gateway webhook 发送。 */
    private AgentResult fallback(InboundEvent event) {
        try {
            Map<String, Object> requestBody = buildChatRequest(event, false);

            String response = http.post()
                .uri("/v1/chat/completions")
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .bodyValue(requestBody)
                .retrieve()
                .bodyToMono(String.class)
                .block();

            JsonNode node = json.readTree(response);
            JsonNode choices = node.get("choices");
            if (choices != null && choices.size() > 0) {
                JsonNode msg = choices.get(0).get("message");
                if (msg != null && msg.get("content") != null) {
                    return AgentResult.reply(msg.get("content").asText());
                }
            }
            return AgentResult.reply("LLM returned empty response");
        } catch (Exception e) {
            return AgentResult.reply("LLM error: " + e.getMessage());
        }
    }

    /** 组装 messages：system（含 dws 上下文）+ Redis Session 历史 + 当前 user。 */
    private Map<String, Object> buildChatRequest(InboundEvent event, boolean stream) {
        Map<String, Object> sysMsg = new HashMap<>();
        sysMsg.put("role", "system");
        sysMsg.put("content", DwsContextBuilder.buildSystemPrompt(
            SYSTEM_PROMPT, dingtalkProps, dwsCli, event));

        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(sysMsg);

        SessionState session = store.getOrCreateSession(event.sessionKey());
        for (Map<String, String> m : session.getMessages()) {
            Map<String, Object> msg = new HashMap<>();
            msg.put("role", m.get("role"));
            msg.put("content", m.get("content"));
            messages.add(msg);
        }

        if (messages.size() == 1) {
            Map<String, Object> userMsg = new HashMap<>();
            userMsg.put("role", "user");
            userMsg.put("content", event.text());
            messages.add(userMsg);
        }

        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("messages", messages);
        body.put("temperature", 0.7);
        body.put("max_tokens", 4096);
        body.put("stream", stream);
        return body;
    }
}
