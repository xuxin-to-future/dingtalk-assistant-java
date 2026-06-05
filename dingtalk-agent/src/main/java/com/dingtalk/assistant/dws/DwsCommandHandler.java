package com.dingtalk.assistant.dws;

import com.dingtalk.assistant.config.DingTalkProperties;
import com.dingtalk.assistant.model.AgentResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 显式 {@code dws ...} 命令处理器（对齐 OpenClaw shell 调用方式）。
 * <p>用户以「dws todo|auth|calendar|contact|doc」开头时，在本机执行 dws CLI。</p>
 */
@Slf4j
@Component
public class DwsCommandHandler {

    /** 白名单：仅允许安全的 dws 子命令前缀 */
    private static final Pattern SAFE_DWS =
        Pattern.compile("^dws\\s+(todo|auth|calendar|contact|doc)\\b", Pattern.CASE_INSENSITIVE);

    private final DingTalkProperties props;
    private final DwsCliClient dwsCli;

    public DwsCommandHandler(DingTalkProperties props, DwsCliClient dwsCli) {
        this.props = props;
        this.dwsCli = dwsCli;
    }

    /**
     * 尝试处理 dws 命令。
     *
     * @return 非 dws 消息返回 null；否则返回 CLI 执行结果文案
     */
    public AgentResult tryHandle(String text) {
        // 1. 开关与前缀检查
        if (text == null || !props.isDwsCliEnabled()) {
            return null;
        }
        String trimmed = text.trim();
        if (!trimmed.toLowerCase().startsWith("dws ")) {
            return null;
        }

        // 2. 白名单校验
        if (!SAFE_DWS.matcher(trimmed).find()) {
            return AgentResult.reply("仅支持以 `dws todo|auth|calendar|contact|doc` 开头的命令。"
                + "创建待办也可用：创建待办：标题");
        }

        // 3. CLI 可用性检查
        if (!dwsCli.isAvailable()) {
            return AgentResult.reply(
                "未找到或未登录 dws。请在运行服务的机器执行：\n"
                    + "npm install -g dingtalk-workspace-cli\n"
                    + "dws auth login");
        }

        // 4. 解析命令行并执行
        List<String> parts = splitCommandLine(trimmed);
        if (parts.isEmpty()) {
            return null;
        }
        parts.set(0, dwsCli.executablePath());
        log.info("Running explicit dws command: {}", parts.subList(0, Math.min(4, parts.size())));
        DwsRunResult result = dwsCli.run(parts);
        return AgentResult.reply(result.toReplyText());
    }

    /** 简易命令行分词，支持单/双引号。 */
    static List<String> splitCommandLine(String line) {
        List<String> tokens = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuote = false;
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQuote) {
                if (c == quote) {
                    inQuote = false;
                } else {
                    cur.append(c);
                }
            } else if (c == '"' || c == '\'') {
                inQuote = true;
                quote = c;
            } else if (Character.isWhitespace(c)) {
                if (cur.length() > 0) {
                    tokens.add(cur.toString());
                    cur.setLength(0);
                }
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) {
            tokens.add(cur.toString());
        }
        return tokens;
    }
}
