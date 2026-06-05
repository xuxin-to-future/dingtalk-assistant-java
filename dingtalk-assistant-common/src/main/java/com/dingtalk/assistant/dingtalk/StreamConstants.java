package com.dingtalk.assistant.dingtalk;

/**
 * 钉钉 Stream / OpenAPI 协议常量（对齐 dingtalk-stream SDK）。
 */
public final class StreamConstants {
    private StreamConstants() {}

    /** Stream 注册连接 URL */
    public static final String GATEWAY_URL = "https://api.dingtalk.com/v1.0/gateway/connections/open";
    /** 旧版 oapi 获取 access_token */
    public static final String GET_TOKEN_URL = "https://oapi.dingtalk.com/gettoken";
    /** 新版 OpenAPI 根路径 */
    public static final String DINGTALK_API = "https://api.dingtalk.com";
    /** 机器人消息回调 topic */
    public static final String TOPIC_ROBOT = "/v1.0/im/bot/messages/get";
    /** 交互卡片按钮回调 topic */
    public static final String TOPIC_CARD = "/v1.0/card/instances/callback";
    /** 默认 AI Card 模板 ID */
    public static final String AI_CARD_TEMPLATE_ID = "02fcf2f4-5e02-4a85-b672-46d1f715543e.schema";
}
