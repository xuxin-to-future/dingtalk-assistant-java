package com.dingtalk.assistant.config;

import com.dingtalk.assistant.dingtalk.StreamConstants;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "dingtalk")
public class DingTalkProperties {
    /** DingTalk app clientId (AppKey) */
    private String clientId;
    /** DingTalk app clientSecret (AppSecret) */
    private String clientSecret;
    /** Logical account name */
    private String accountId = "default-bot";
    /** 异步主动 ACK 文案（与 AI Card 流式并用时易乱序，默认关闭） */
    private boolean asyncMode = false;
    /** Async mode ACK text */
    private String ackText = "Task received, processing...";
    /** Prefer LLM model chat when API key is configured */
    private boolean llmEnabled = true;
    /** Attach thinking emoji while processing; recall in finally */
    private boolean emotionEnabled = true;
    /** Send queue-busy phrase when session is still processing */
    private boolean queueBusyAckEnabled = true;
    /** 流式 AI Card 模板（Markdown 流式，callbackType=STREAM），见 connector card.ts */
    private String aiCardTemplateId = StreamConstants.AI_CARD_TEMPLATE_ID;
    /** 识别「创建待办」类指令 */
    private boolean todoEnabled = true;
    /** 优先用 dws CLI 创建待办（无需 qyapi_get_member） */
    private boolean dwsCliEnabled = true;
    /** dws 可执行文件路径 */
    private String dwsCliPath = "dws";
    /** dws 子进程超时（秒） */
    private int dwsCliTimeoutSeconds = 60;
    /**
     * 可选：个人委托授权 H5 落地页（统一授权套件 openAuth）。
     * 配置后机器人会在权限失败时把带 staffId 的链接发给用户。
     */
    private String userAuthLandingUrl;
    /** 企业 CorpId（个人授权 H5 需要时可填） */
    private String corpId;
}
