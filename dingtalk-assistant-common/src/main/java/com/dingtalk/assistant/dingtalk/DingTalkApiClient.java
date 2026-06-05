package com.dingtalk.assistant.dingtalk;

import com.dingtalk.assistant.config.DingTalkProperties;
import com.dingtalk.assistant.model.StreamEndpoint;
import com.dingtalk.assistant.auth.DingTalkAuthGuide;
import com.dingtalk.assistant.auth.UnionIdResolveResult;
import com.dingtalk.assistant.todo.TodoCreateResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.*;

import static com.dingtalk.assistant.dingtalk.StreamConstants.*;

/**
 * 钉钉 OpenAPI 客户端（Gateway 与 Agent 共享）。
 * <p>职责：access_token、Stream 注册、webhook/主动消息、表情、AI Card、待办等。</p>
 */
@Slf4j
@Component
public class DingTalkApiClient {

    private final DingTalkProperties props;
    private final WebClient http;
    private final ObjectMapper json;

    private volatile String accessToken;
    private volatile long tokenExpiresAt;
    private final Map<String, String> unionIdCache = new java.util.concurrent.ConcurrentHashMap<>();

    public DingTalkApiClient(DingTalkProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
        this.http = WebClient.builder()
            .codecs(c -> c.defaultCodecs().maxInMemorySize(1_000_000))
            .build();
    }

    // ----------------------------------------------------------------
    // Access Token（oapi gettoken，带内存缓存与双重检查锁）
    // ----------------------------------------------------------------

    /** 获取 access_token；过期前 60 秒自动刷新。 */
    public String getAccessToken() {
        if (accessToken != null && System.currentTimeMillis() < tokenExpiresAt - 60_000) {
            return accessToken;
        }
        synchronized (this) {
            Map<?, ?> resp = http.get()
                .uri(GET_TOKEN_URL + "?appkey={key}&appsecret={secret}",
                     props.getClientId(), props.getClientSecret())
                .retrieve()
                .bodyToMono(Map.class)
                .block();
            accessToken = (String) resp.get("access_token");
            tokenExpiresAt = System.currentTimeMillis() + 7_200_000L;
            log.info("DingTalk access token refreshed");
            return accessToken;
        }
    }

    // ----------------------------------------------------------------
    // Todo (钉钉待办 — 对齐 dws todo task create，走 OpenAPI)
    // ----------------------------------------------------------------

    /**
     * staffId → unionId（oapi user/get，与 connector getUnionId 一致）。
     */
    public UnionIdResolveResult resolveUnionId(String staffId) {
        if (staffId == null || staffId.trim().isEmpty()) {
            return UnionIdResolveResult.fail(null, "staffId empty");
        }
        String cached = unionIdCache.get(staffId);
        if (cached != null) {
            return UnionIdResolveResult.ok(cached);
        }
        try {
            String token = getAccessToken();
            Map<?, ?> resp = http.get()
                .uri("https://oapi.dingtalk.com/user/get?access_token={token}&userid={userid}",
                    token, staffId)
                .retrieve()
                .bodyToMono(Map.class)
                .block();
            if (resp == null) {
                return UnionIdResolveResult.fail(null, "empty response");
            }
            Object errcode = resp.get("errcode");
            if (errcode != null && !"0".equals(String.valueOf(errcode))) {
                String errmsg = resp.get("errmsg") != null ? resp.get("errmsg").toString() : "";
                log.warn("getUnionId failed: errcode={} errmsg={}", errcode, errmsg);
                return UnionIdResolveResult.fail(String.valueOf(errcode), errmsg);
            }
            String unionId = (String) resp.get("unionid");
            if (unionId != null && !unionId.isEmpty()) {
                unionIdCache.put(staffId, unionId);
                log.debug("Resolved unionId: staffId={} unionId={}", staffId, unionId);
                return UnionIdResolveResult.ok(unionId);
            }
        } catch (Exception e) {
            log.warn("getUnionId error staffId={}: {}", staffId, e.getMessage());
            return UnionIdResolveResult.fail(null, e.getMessage());
        }
        return UnionIdResolveResult.fail(null, "unionid missing in response");
    }

    /** staffId → unionId 便捷方法，失败返回 null。 */
    public String getUnionIdByStaffId(String staffId) {
        UnionIdResolveResult r = resolveUnionId(staffId);
        return r.isOk() ? r.getUnionId() : null;
    }

    /**
     * 创建个人待办（执行者为当前用户）。
     * API: POST /v1.0/todo/users/{unionId}/tasks?operatorId={unionId}
     */
    @SuppressWarnings("unchecked")
    public TodoCreateResult createTodoTask(String executorStaffId, String title,
                                           Long dueTimeMs, Integer priority) {
        UnionIdResolveResult union = resolveUnionId(executorStaffId);
        if (!union.isOk()) {
            String msg;
            if (union.isMissingAppScope()) {
                msg = DingTalkAuthGuide.appScopeDeniedMessage(props, union.getErrmsg());
            } else {
                msg = "无法解析用户 unionId：" + union.getErrmsg();
            }
            msg = msg + DingTalkAuthGuide.userDelegateAuthHint(props, executorStaffId);
            return TodoCreateResult.fail(msg);
        }
        String unionId = union.getUnionId();

        String token = getAccessToken();
        Map<String, Object> body = new HashMap<>();
        body.put("subject", title);
        body.put("executorIds", Collections.singletonList(unionId));
        body.put("creatorId", unionId);
        if (dueTimeMs != null) {
            body.put("dueTime", dueTimeMs);
        }
        if (priority != null) {
            body.put("priority", priority);
        }
        Map<String, String> notify = new HashMap<>();
        notify.put("dingNotify", "1");
        body.put("notifyConfigs", notify);

        String uri = DINGTALK_API + "/v1.0/todo/users/" + unionId + "/tasks?operatorId=" + unionId;
        String raw = tryPost(uri, token, body);
        if (!isSuccess(raw)) {
            log.error("Create todo failed: {}", raw);
            return TodoCreateResult.fail("创建待办失败，请确认应用已开通「待办写」权限。详情见日志。");
        }

        String taskId = extractTaskId(raw);
        String msg = taskId != null
            ? "已创建待办：**" + title + "**\n任务 ID：`" + taskId + "`"
            : "已创建待办：**" + title + "**";
        return TodoCreateResult.ok(taskId, msg);
    }

    @SuppressWarnings("unchecked")
    private String extractTaskId(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            String body = extractResponseBody(raw);
            Map<?, ?> m = json.readValue(body, Map.class);
            Object id = m.get("id");
            if (id == null) {
                id = m.get("taskId");
            }
            return id != null ? id.toString() : null;
        } catch (Exception e) {
            log.debug("Parse taskId failed: {}", e.getMessage());
            return null;
        }
    }

    // ----------------------------------------------------------------
    // Stream 注册（换取 WebSocket endpoint + ticket）
    // ----------------------------------------------------------------

    /**
     * 注册 Stream 连接，订阅机器人消息与卡片回调。
     *
     * @return endpoint 与一次性 ticket，用于拼接 WebSocket URL
     */
    public StreamEndpoint registerStream() {
        // 1. 组装订阅列表：EVENT + ROBOT + CARD
        Map<String, String> eventSub = new HashMap<>();
        eventSub.put("type", "EVENT");
        eventSub.put("topic", "*");
        Map<String, String> callbackSub = new HashMap<>();
        callbackSub.put("type", "CALLBACK");
        callbackSub.put("topic", TOPIC_ROBOT);
        Map<String, String> cardCallbackSub = new HashMap<>();
        cardCallbackSub.put("type", "CALLBACK");
        cardCallbackSub.put("topic", TOPIC_CARD);
        List<Map<String, String>> subscriptions = new ArrayList<>();
        subscriptions.add(eventSub);
        subscriptions.add(callbackSub);
        subscriptions.add(cardCallbackSub);

        Map<String, Object> body = new HashMap<>();
        body.put("clientId", props.getClientId());
        body.put("clientSecret", props.getClientSecret());
        body.put("ua", "");
        body.put("subscriptions", subscriptions);

        Map<?, ?> resp = http.post()
            .uri(GATEWAY_URL)
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .bodyValue(body)
            .retrieve()
            .bodyToMono(Map.class)
            .block();

        String endpoint = (String) resp.get("endpoint");
        String ticket = (String) resp.get("ticket");
        log.info("Stream registration OK: endpoint={}", endpoint != null ? endpoint.substring(0, 40) : "null");
        return new StreamEndpoint(endpoint, ticket);
    }

    // ----------------------------------------------------------------
    // 消息发送（sessionWebhook 回复 / 主动消息）
    // ----------------------------------------------------------------

    /** 通过入站回调里的 sessionWebhook 回复纯文本。 */
    public boolean sendTextByWebhook(String webhook, String content) {
        Map<String, Object> textMap = new HashMap<>();
        textMap.put("content", content);
        Map<String, Object> payload = new HashMap<>();
        payload.put("msgtype", "text");
        payload.put("text", textMap);
        return postWebhook(webhook, payload);
    }

    /** 通过 sessionWebhook 回复 Markdown。 */
    public boolean sendMarkdownByWebhook(String webhook, String title, String text) {
        Map<String, Object> mdMap = new HashMap<>();
        mdMap.put("title", title);
        mdMap.put("text", text);
        Map<String, Object> payload = new HashMap<>();
        payload.put("msgtype", "markdown");
        payload.put("markdown", mdMap);
        return postWebhook(webhook, payload);
    }

    /**
     * 主动发文本（不依赖 webhook），用于异步 ACK、排队提示等。
     *
     * @param target type=group 时需 openConversationId；type=user 时需 userId
     */
    public void sendProactiveText(Map<String, String> target, String text, String robotCode) {
        String token = getAccessToken();
        Map<String, Object> body = new HashMap<>();
        body.put("robotCode", robotCode);
        body.put("msgKey", "sampleText");
        try {
            Map<String, String> msgParamMap = new HashMap<>();
            msgParamMap.put("content", text);
            body.put("msgParam", json.writeValueAsString(msgParamMap));
        } catch (Exception e) {
            log.warn("Failed to serialize msgParam: {}", e.getMessage());
            return;
        }

        String uri;
        if ("group".equals(target.get("type"))) {
            body.put("openConversationId", target.get("openConversationId"));
            uri = DINGTALK_API + "/v1.0/robot/groupMessages/send";
        } else {
            body.put("userIds", java.util.Collections.singletonList(target.get("userId")));
            uri = DINGTALK_API + "/v1.0/robot/oToMessages/batchSend";
        }
        try {
            http.post()
                .uri(uri)
                .header("x-acs-dingtalk-access-token", token)
                .header("Content-Type", "application/json")
                .bodyValue(body)
                .retrieve()
                .toBodilessEntity()
                .block();
        } catch (Exception e) {
            log.warn("Proactive send failed (non-critical): {}", e.getMessage());
        }
    }

    // ----------------------------------------------------------------
    // 思考表情（接入层 ReplyEnhancements 使用）
    // ----------------------------------------------------------------

    /** 在消息上添加「思考中」表情。 */
    public void addEmotion(String msgId, String conversationId, String robotCode) {
        emotionCall("reply", msgId, conversationId, robotCode);
    }

    /** 撤回思考表情（回复完成或 AI Card 结束后）。 */
    public void recallEmotion(String msgId, String conversationId, String robotCode) {
        emotionCall("recall", msgId, conversationId, robotCode);
    }

    private void emotionCall(String action, String msgId, String conversationId, String robotCode) {
        if (msgId == null || conversationId == null) return;
        Map<String, String> textEmotion = new HashMap<>();
        textEmotion.put("emotionId", "2659900");
        textEmotion.put("emotionName", "thinking");
        textEmotion.put("text", "thinking");
        textEmotion.put("backgroundId", "im_bg_1");

        Map<String, Object> body = new HashMap<>();
        body.put("robotCode", robotCode);
        body.put("openMsgId", msgId);
        body.put("openConversationId", conversationId);
        body.put("emotionType", 2);
        body.put("emotionName", "thinking");
        body.put("textEmotion", textEmotion);
        try {
            http.post()
                .uri(DINGTALK_API + "/v1.0/robot/emotion/" + action)
                .header("x-acs-dingtalk-access-token", getAccessToken())
                .header("Content-Type", "application/json")
                .bodyValue(body)
                .retrieve()
                .toBodilessEntity()
                .block();
        } catch (Exception e) {
            log.debug("Emotion {} failed (non-critical): {}", action, e.getMessage());
        }
    }

    // ----------------------------------------------------------------
    // AI Card 流式卡片（LlmStreamAgent 直连，不经 Gateway MQ）
    // ----------------------------------------------------------------

    /**
     * 创建并投放流式 AI Card（POST /instances + POST /deliver，与 connector card.ts 一致）。
     * 注：createAndDeliverHTTP 在当前租户返回 404，不使用。
     */
    public Map<String, Object> createAndDeliverCard(Map<String, String> target, String robotCode) {
        String token = getAccessToken();
        String cardInstanceId = "card_" + System.currentTimeMillis() + "_"
            + UUID.randomUUID().toString().substring(0, 8);
        return createAndDeliverCardLegacy(
            token, cardInstanceId, target, resolveRobotCode(robotCode), resolveAiCardTemplateId());
    }

    private Map<String, Object> createAndDeliverCardLegacy(
        String token, String cardInstanceId, Map<String, String> target,
        String robotCode, String templateId) {

        Map<String, String> configMap = new HashMap<>();
        configMap.put("config", "{\"autoLayout\":true}");
        Map<String, Object> cardDataMap = new HashMap<>();
        cardDataMap.put("cardParamMap", configMap);

        Map<String, Object> createBody = new HashMap<>();
        createBody.put("cardTemplateId", templateId);
        createBody.put("outTrackId", cardInstanceId);
        createBody.put("cardData", cardDataMap);
        createBody.put("callbackType", "STREAM");

        Map<String, Boolean> supportForward = new HashMap<>();
        supportForward.put("supportForward", true);
        createBody.put("imGroupOpenSpaceModel", supportForward);
        createBody.put("imRobotOpenSpaceModel", supportForward);

        String createResp = tryPost(DINGTALK_API + "/v1.0/card/instances", token, createBody);
        if (!isSuccess(createResp)) {
            log.error("AI Card legacy create failed: {}", createResp);
            return null;
        }

        Map<String, Object> deliverBody = buildDeliverBody(cardInstanceId, target, robotCode);
        String deliverResp = tryPost(DINGTALK_API + "/v1.0/card/instances/deliver", token, deliverBody);
        if (!isSuccess(deliverResp)) {
            log.error("AI Card legacy deliver failed: {}", deliverResp);
            return null;
        }

        log.info("AI Card created: {} template={}", cardInstanceId, templateId);
        return buildResult(cardInstanceId, token);
    }

    private String resolveAiCardTemplateId() {
        String id = props.getAiCardTemplateId();
        if (id != null && !id.trim().isEmpty()) {
            return id.trim();
        }
        return AI_CARD_TEMPLATE_ID;
    }

    private String resolveRobotCode(String robotCode) {
        if (robotCode != null && !robotCode.trim().isEmpty()) {
            return robotCode.trim();
        }
        return props.getClientId();
    }

    private static boolean isHttp2xx(String tryPostResult) {
        if (tryPostResult == null) {
            return false;
        }
        if (tryPostResult.startsWith("HTTP ")) {
            int space = tryPostResult.indexOf(' ');
            int pipe = tryPostResult.indexOf(" | ");
            if (space >= 0 && pipe > space) {
                try {
                    int status = Integer.parseInt(tryPostResult.substring(space + 1, pipe).trim());
                    return status >= 200 && status < 300;
                } catch (NumberFormatException ignored) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * 流式更新 AI Card 内容。
     *
     * @param finished true 表示最后一次更新，会设置卡片为完成状态
     */
    @SuppressWarnings("unchecked")
    public void streamCard(Map<String, Object> card, String content, boolean finished) {
        if (card == null) return;
        String cardInstanceId = (String) card.get("cardInstanceId");
        String token = (String) card.get("accessToken");

        // First call: set INPUTING status
        if (!(boolean) card.getOrDefault("inputingStarted", false)) {
            setCardStatus(cardInstanceId, token, content, "2");
            card.put("inputingStarted", true);
            if (finished) {
                setCardStatus(cardInstanceId, token, content, "3");
                return;
            }
        }

        // Stream content
        String streamContent = finished ? content : content.replaceAll("\\n$", "");
        Map<String, Object> body = new HashMap<>();
        body.put("outTrackId", cardInstanceId);
        body.put("guid", System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 6));
        body.put("key", "msgContent");
        body.put("content", streamContent);
        body.put("isFull", true);
        body.put("isFinalize", finished);
        body.put("isError", false);
        try {
            http.put()
                .uri(DINGTALK_API + "/v1.0/card/streaming")
                .headers(h -> {
                    h.set("x-acs-dingtalk-access-token", token);
                    h.set("Content-Type", "application/json");
                })
                .bodyValue(body)
                .retrieve()
                .toBodilessEntity()
                .block();
        } catch (Exception e) {
            log.error("AI Card stream failed: {}", e.getMessage());
        }

        if (finished) {
            setCardStatus(cardInstanceId, token, content, "3");
        }
    }

    /** POST helper — logs full HTTP status + body. Returns "HTTP {code} | {body}" or null. */
    private String tryPost(String uri, String token, Map<String, Object> body) {
        try {
            String resp = http.post()
                .uri(uri)
                .headers(h -> {
                    h.set("x-acs-dingtalk-access-token", token);
                    h.set("Content-Type", "application/json");
                })
                .bodyValue(body)
                .exchangeToMono(clientResp -> {
                    int status = clientResp.statusCode().value();
                    return clientResp.bodyToMono(String.class)
                        .defaultIfEmpty("")
                        .map(b -> "HTTP " + status + " | " + b);
                })
                .block();
            if (isHttp2xx(resp)) {
                log.debug("POST {} → {}", uri, resp);
            } else {
                log.warn("POST {} → {}", uri, resp);
            }
            return resp;
        } catch (Exception e) {
            log.error("POST {} FAILED: {}", uri, e.getMessage(), e);
            return null;
        }
    }

    boolean isSuccess(String raw) {
        if (raw == null || raw.isEmpty()) {
            return false;
        }
        if (!isHttp2xx(raw)) {
            return false;
        }
        String body = extractResponseBody(raw);
        if (body.isEmpty()) {
            return true;
        }
        try {
            Map<?, ?> m = json.readValue(body, Map.class);
            Object success = m.get("success");
            if (Boolean.TRUE.equals(success)) {
                return true;
            }
            if (Boolean.FALSE.equals(success)) {
                return false;
            }
            Object code = m.get("errcode");
            return code == null || "0".equals(String.valueOf(code));
        } catch (Exception e) {
            return true;
        }
    }

    private static String extractResponseBody(String raw) {
        int pipeIdx = raw.indexOf(" | ");
        return pipeIdx >= 0 ? raw.substring(pipeIdx + 3) : raw;
    }

    private Map<String, Object> buildResult(String outTrackId, String token) {
        Map<String, Object> result = new HashMap<>();
        result.put("cardInstanceId", outTrackId);
        result.put("accessToken", token);
        result.put("inputingStarted", false);
        return result;
    }

    // ----------------------------------------------------------------
    // Internal helpers
    // ----------------------------------------------------------------

    private boolean postWebhook(String webhook, Map<String, Object> payload) {
        try {
            Map<?, ?> resp = http.post()
                .uri(webhook)
                .headers(h -> {
                    h.set("x-acs-dingtalk-access-token", getAccessToken());
                    h.set("Content-Type", "application/json");
                })
                .bodyValue(payload)
                .retrieve()
                .bodyToMono(Map.class)
                .block();
            Integer errcode = (Integer) resp.get("errcode");
            if (errcode != null && errcode != 0) {
                log.error("Webhook failed: errcode={} errmsg={}", errcode, resp.get("errmsg"));
                return false;
            }
            return true;
        } catch (Exception e) {
            log.error("Webhook HTTP error: {}", e.getMessage());
            return false;
        }
    }

    private void setCardStatus(String id, String token, String content, String flowStatus) {
        try {
            Map<String, String> cardParamMap = new HashMap<>();
            cardParamMap.put("flowStatus", flowStatus);
            cardParamMap.put("msgContent", content);
            cardParamMap.put("staticMsgContent", "");
            cardParamMap.put("sys_full_json_obj", "{\"order\":[\"msgContent\"]}");
            cardParamMap.put("config", "{\"autoLayout\":true}");

            Map<String, Object> cardData = new HashMap<>();
            cardData.put("cardParamMap", cardParamMap);

            Map<String, Object> body = new HashMap<>();
            body.put("outTrackId", id);
            body.put("cardData", cardData);
            if ("3".equals(flowStatus)) {
                Map<String, Boolean> updateOpts = new HashMap<>();
                updateOpts.put("updateCardDataByKey", true);
                body.put("cardUpdateOptions", updateOpts);
            } else {
                body.put("cardUpdateOptions", Collections.emptyMap());
            }

            http.put()
                .uri(DINGTALK_API + "/v1.0/card/instances")
                .headers(h -> {
                    h.set("x-acs-dingtalk-access-token", token);
                    h.set("Content-Type", "application/json");
                })
                .bodyValue(body)
                .retrieve()
                .toBodilessEntity()
                .block();
            if ("3".equals(flowStatus)) {
                log.info("AI Card FINISHED: {}", id);
            }
        } catch (Exception e) {
            log.error("AI Card status {} failed: {}", flowStatus, e.getMessage());
        }
    }

    private static Map<String, Object> buildDeliverBody(
        String cardInstanceId, Map<String, String> target, String robotCode) {
        Map<String, Object> base = new HashMap<>();
        base.put("outTrackId", cardInstanceId);
        base.put("userIdType", 1);

        if ("group".equals(target.get("type"))) {
            Map<String, Object> deliver = new HashMap<>(base);
            deliver.put("openSpaceId", "dtv1.card//IM_GROUP." + target.get("openConversationId"));
            Map<String, String> imGroupModel = new HashMap<>();
            imGroupModel.put("robotCode", robotCode);
            deliver.put("imGroupOpenDeliverModel", imGroupModel);
            return deliver;
        }

        Map<String, Object> deliver = new HashMap<>(base);
        deliver.put("openSpaceId", "dtv1.card//IM_ROBOT." + target.get("userId"));
        Map<String, String> extension = new HashMap<>();
        extension.put("dynamicSummary", "true");
        Map<String, Object> imRobotModel = new HashMap<>();
        imRobotModel.put("spaceType", "IM_ROBOT");
        imRobotModel.put("robotCode", robotCode);
        imRobotModel.put("extension", extension);
        deliver.put("imRobotOpenDeliverModel", imRobotModel);
        return deliver;
    }
}
