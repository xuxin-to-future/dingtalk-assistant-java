package com.dingtalk.assistant.dingtalk;

import com.dingtalk.assistant.config.DingTalkProperties;
import com.dingtalk.assistant.model.CardActionEvent;
import com.dingtalk.assistant.model.RawDingTalkCallback;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static com.dingtalk.assistant.dingtalk.StreamConstants.TOPIC_CARD;
import static com.dingtalk.assistant.dingtalk.StreamConstants.TOPIC_ROBOT;

/**
 * 钉钉 Stream 模式 WebSocket 客户端（Gateway 专用）。
 * <p>
 * 运行在独立后台线程 {@code dingtalk-stream} 中，不阻塞 Spring 主线程。
 * 协议：注册 ticket → 阻塞建连 → 长连接收消息 → 断线后指数退避重连。
 * </p>
 */
@Slf4j
@Component
public class DingTalkStreamClient {

    /** 握手超时（秒） */
    private static final int CONNECT_TIMEOUT_SEC = 30;

    private final DingTalkApiClient apiClient;
    private final DingTalkProperties props;
    private final ObjectMapper json = new ObjectMapper();

    /** 机器人文本消息回调，由 GatewayApplication 注入 */
    private Consumer<RawDingTalkCallback> onMessage;
    /** 交互卡片按钮回调 */
    private Consumer<CardActionEvent> onCardAction;
    /** 控制重连循环是否继续 */
    private volatile boolean running = true;

    public DingTalkStreamClient(DingTalkApiClient apiClient, DingTalkProperties props) {
        this.apiClient = apiClient;
        this.props = props;
    }

    /** 注册 TOPIC_ROBOT 消息处理器。 */
    public void setOnMessage(Consumer<RawDingTalkCallback> onMessage) {
        this.onMessage = onMessage;
    }

    /** 注册 TOPIC_CARD 卡片按钮处理器。 */
    public void setOnCardAction(Consumer<CardActionEvent> onCardAction) {
        this.onCardAction = onCardAction;
    }

    /**
     * 启动 Stream 守护线程。
     * <p>仅起一个后台线程；业务处理在 {@link #handleFrame} 的 IO 回调线程中异步执行。</p>
     */
    public void start() {
        Thread t = new Thread(this::runLoop, "dingtalk-stream");
        t.setDaemon(false);
        t.start();
    }

    /**
     * 重连主循环：单次连接结束（正常断开或异常）后，成功则重置退避，失败则指数退避再试。
     */
    private void runLoop() {
        long backoffMs = 1000;
        while (running) {
            try {
                // 1. 建立并保持一条长连接，直到断开才返回
                connectOnce();
                // 2. 正常断线：重置退避，立即尝试重连
                backoffMs = 1000;
            } catch (Exception e) {
                // 3. 建连/握手失败：退避后重试，避免打爆钉钉
                log.error("Stream connection error, retry in {}ms: {}", backoffMs, e.getMessage());
                sleep(backoffMs);
                backoffMs = Math.min(backoffMs * 2, 30000);
            }
        }
    }

    /**
     * 单次连接生命周期。
     *
     * <p>步骤：</p>
     * <ol>
     *   <li>调用 OpenAPI 注册 Stream，获取 endpoint + ticket</li>
     *   <li>{@link WebSocketClient#connectBlocking} 阻塞等到握手完成</li>
     *   <li>{@link CountDownLatch#await} 阻塞等到 onClose（替代轮询 isOpen）</li>
     *   <li>清理关闭 socket</li>
     * </ol>
     */
    private void connectOnce() throws Exception {
        // 1. 向钉钉注册 Stream 连接，换取一次性 ticket
        com.dingtalk.assistant.model.StreamEndpoint ep = apiClient.registerStream();
        String wsUrl = ep.endpoint() + "?ticket=" + ep.ticket();
        log.info("Connecting Stream WebSocket...");

        // 2. onClose 时 countDown，主线程据此知道「本轮连接已结束」
        final CountDownLatch disconnected = new CountDownLatch(1);

        WebSocketClient ws = new WebSocketClient(new URI(wsUrl)) {
            @Override
            public void onOpen(ServerHandshake handshake) {
                log.info("Stream WebSocket connected");
            }

            @Override
            public void onMessage(String message) {
                // 在 WebSocket IO 线程异步处理，不阻塞 connectOnce 等待循环
                handleFrame(message);
            }

            @Override
            public void onClose(int code, String reason, boolean remote) {
                log.warn("Stream WebSocket closed: code={} reason={} remote={}", code, reason, remote);
                disconnected.countDown();
            }

            @Override
            public void onError(Exception ex) {
                log.error("Stream WebSocket error: {}", ex.getMessage());
                // 若握手后出错，确保能退出 await，进入重连
                if (!isOpen()) {
                    disconnected.countDown();
                }
            }
        };

        // 3. 阻塞建连（库内实现，替代手写 synchronized/wait）
        boolean connected = ws.connectBlocking(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS);
        if (!connected || !ws.isOpen()) {
            disconnected.countDown();
            throw new IOException("Stream WebSocket connect timeout or failed");
        }

        // 4. 挂起直到连接断开；返回后 runLoop 会发起新一轮 connectOnce
        disconnected.await();

        // 5. 确保资源释放
        if (ws.isOpen()) {
            ws.close();
        }
    }

    /**
     * 解析单帧 JSON，按 type 分发。
     * <ul>
     *   <li>SYSTEM — 心跳/订阅确认</li>
     *   <li>EVENT — 当前 demo 不处理</li>
     *   <li>CALLBACK — 用户消息或卡片按钮</li>
     * </ul>
     */
    @SuppressWarnings("unchecked")
    private void handleFrame(String raw) {
        try {
            Map<String, Object> msg = json.readValue(raw, Map.class);
            String type = str(msg.get("type"));
            if ("SYSTEM".equals(type)) {
                handleSystem(msg);
            } else if ("EVENT".equals(type)) {
                // EVENT 帧：当前 demo 机器人路径不处理
            } else if ("CALLBACK".equals(type)) {
                handleCallback(msg);
            } else {
                log.debug("Ignored stream frame type: {}", type);
            }
        } catch (Exception e) {
            log.warn("Parse stream frame failed: {}", e.getMessage());
        }
    }

    /**
     * 解析 CALLBACK 帧。
     * <p>headers.topic 区分 {@link StreamConstants#TOPIC_ROBOT} 与 {@link StreamConstants#TOPIC_CARD}。</p>
     */
    @SuppressWarnings("unchecked")
    private void handleCallback(Map<String, Object> msg) {
        // 1. 读取 topic 与 messageId
        Map<String, Object> headers = map(msg.get("headers"));
        String topic = str(headers.get("topic"));
        String messageId = str(headers.get("messageId"));

        // 2. data 可能是 JSON 字符串或已解析对象
        Object rawData = msg.get("data");
        Map<String, Object> data;
        try {
            if (rawData instanceof String) {
                data = json.readValue((String) rawData, Map.class);
            } else {
                data = map(rawData);
            }
        } catch (Exception e) {
            log.warn("Parse callback data failed: {}", e.getMessage());
            return;
        }

        // 3. 分发给 Gateway 注入的回调
        if (TOPIC_ROBOT.equals(topic) && onMessage != null) {
            onMessage.accept(new RawDingTalkCallback(props.getAccountId(), messageId, data));
        } else if (TOPIC_CARD.equals(topic) && onCardAction != null) {
            onCardAction.accept(parseCardAction(data));
        } else {
            log.debug("Unhandled callback topic: {}", topic);
        }
    }

    /** 将卡片回调 data 规范为 {@link CardActionEvent}。 */
    private CardActionEvent parseCardAction(Map<String, Object> data) {
        String cardInstanceId = str(data.get("cardInstanceId"));
        String outTrackId = str(data.get("outTrackId"));
        String userId = str(data.get("userId"));
        String conversationId = str(data.get("openConversationId"));
        if (conversationId == null) {
            conversationId = str(data.get("conversationId"));
        }
        String callbackKey = str(data.get("callbackKey"));
        if (callbackKey == null && data.get("content") instanceof Map) {
            callbackKey = str(((Map<?, ?>) data.get("content")).get("cardPrivateData"));
        }
        String conversationType = str(data.get("conversationType"));
        String botClientId = str(data.get("robotCode"));
        if (botClientId == null) {
            botClientId = props.getClientId();
        }
        return new CardActionEvent(cardInstanceId, outTrackId, userId, conversationId,
            callbackKey, conversationType, botClientId, data);
    }

    /** 处理 SYSTEM 帧（心跳、连接状态等），当前仅打 debug 日志。 */
    private void handleSystem(Map<String, Object> msg) {
        Map<String, Object> headers = map(msg.get("headers"));
        String topic = str(headers.get("topic"));
        log.debug("SYSTEM topic={}", topic);
    }

    private static String str(Object o) {
        return o != null ? o.toString() : null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        if (o instanceof Map) {
            return (Map<String, Object>) o;
        }
        return new HashMap<>();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
