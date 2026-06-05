package com.dingtalk.assistant.dws;

import com.dingtalk.assistant.config.DingTalkProperties;
import com.dingtalk.assistant.model.InboundEvent;

/**
 * 构建 LLM system prompt 补充段（bot 上下文 + dws 技能提示）。
 * <p>对齐 OpenClaw gateway botContext，注入 senderStaffId、dws 可用性等。</p>
 */
public final class DwsContextBuilder {

    private static final String SKILL_HINT =
        "\n\n## DingTalk workspace (dws)\n"
            + "- Prefer structured todo: 创建待办：标题  or  /todo 标题\n"
            + "- Advanced: user may send a line starting with `dws ` (e.g. dws todo task create --title X --executors STAFF_ID)\n"
            + "- Executors use staffId; for the current user use the staffId below.\n"
            + "- Server must have `dws auth login` when dws-cli-enabled is true.\n";

    private DwsContextBuilder() {
    }

    /** 在基础 system prompt 后追加 dws 说明与当前用户/机器人上下文。 */
    public static String buildSystemPrompt(String basePrompt, DingTalkProperties props,
                                           DwsCliClient dwsCli, InboundEvent event) {
        StringBuilder sb = new StringBuilder(basePrompt);
        sb.append(SKILL_HINT);
        sb.append("\n## Bot context\n");
        if (props.getClientId() != null && !props.getClientId().isEmpty()) {
            sb.append("- clientId: ").append(props.getClientId()).append('\n');
        }
        if (event.senderStaffId() != null && !event.senderStaffId().isEmpty()) {
            sb.append("- senderStaffId: ").append(event.senderStaffId()).append('\n');
        }
        if (event.senderNick() != null && !event.senderNick().isEmpty()) {
            sb.append("- senderNick: ").append(event.senderNick()).append('\n');
        }
        if (props.isDwsCliEnabled()) {
            sb.append("- dwsCli: ").append(dwsCli.isAvailable() ? "available" : "not installed or not logged in")
                .append('\n');
        } else {
            sb.append("- dwsCli: disabled (OpenAPI fallback for todo only)\n");
        }
        return sb.toString();
    }
}
