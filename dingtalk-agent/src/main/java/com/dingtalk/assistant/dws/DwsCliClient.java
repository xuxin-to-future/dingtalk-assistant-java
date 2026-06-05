package com.dingtalk.assistant.dws;

import com.dingtalk.assistant.config.DingTalkProperties;
import com.dingtalk.assistant.todo.TodoCreateResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 调用本机 {@code dws} CLI 访问钉钉产品能力（待办、表格等）。
 * <p>优势：无需 OpenAPI 通讯录 unionId 权限；需服务机安装并登录 dws。</p>
 */
@Slf4j
@Component
public class DwsCliClient {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter ISO_OFFSET =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

    private final DingTalkProperties props;
    private final ObjectMapper json;
    private volatile String resolvedExecutable;

    public DwsCliClient(DingTalkProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
    }

    private String executable() {
        String cached = resolvedExecutable;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            if (resolvedExecutable == null) {
                resolvedExecutable = DwsExecutableResolver.resolve(props.getDwsCliPath());
            }
            return resolvedExecutable;
        }
    }

    /**
     * 执行任意 dws 子命令。
     *
     * @param command 首元素为 dws 可执行文件路径，后续为参数
     */
    public DwsRunResult run(List<String> command) {
        if (!props.isDwsCliEnabled()) {
            return new DwsRunResult(1, "", "dws CLI 未启用");
        }
        try {
            ProcessResult result = runCommandWithOutput(command, props.getDwsCliTimeoutSeconds());
            return new DwsRunResult(result.exitCode, result.stdout, result.stderr);
        } catch (Exception e) {
            log.error("dws run error: {}", e.getMessage());
            return new DwsRunResult(1, "", e.getMessage());
        }
    }

    /** 探测 dws 是否已安装且可执行（dws --version 退出码 0）。 */
    public boolean isAvailable() {
        try {
            int code = runCommand(listOf(executable(), "--version"), 10);
            return code == 0;
        } catch (Exception e) {
            log.warn("dws not available (path={}): {}", executable(), e.getMessage());
            return false;
        }
    }

    public TodoCreateResult createTodo(String executorStaffId, String title,
                                       Long dueTimeMs, Integer priority) {
        if (!props.isDwsCliEnabled()) {
            return TodoCreateResult.fail("dws CLI 未启用");
        }
        if (!isAvailable()) {
            return TodoCreateResult.fail(
                "未找到或未执行 dws。请安装：npm install -g dingtalk-workspace-cli，"
                    + "执行 dws auth login；Windows 可在 application.yml 配置 "
                    + "dingtalk.dws-cli-path: %APPDATA%/npm/dws.cmd");
        }

        List<String> cmd = new ArrayList<>();
        cmd.add(executable());
        cmd.add("todo");
        cmd.add("task");
        cmd.add("create");
        cmd.add("--title");
        cmd.add(title);
        cmd.add("--executors");
        cmd.add(executorStaffId);
        if (priority != null) {
            cmd.add("--priority");
            cmd.add(String.valueOf(priority));
        }
        if (dueTimeMs != null) {
            cmd.add("--due");
            cmd.add(formatDue(dueTimeMs));
        }
        if (props.getClientId() != null && !props.getClientId().isEmpty()) {
            cmd.add("--client-id");
            cmd.add(props.getClientId());
        }
        cmd.add("--format");
        cmd.add("json");

        try {
            ProcessResult result = runCommandWithOutput(cmd, props.getDwsCliTimeoutSeconds());
            if (result.exitCode != 0) {
                log.warn("dws todo create failed exit={} stderr={}", result.exitCode, result.stderr);
                return TodoCreateResult.fail(formatDwsError(result));
            }
            return parseCreateResponse(title, result.stdout);
        } catch (Exception e) {
            log.error("dws todo create error: {}", e.getMessage());
            return TodoCreateResult.fail("dws 执行异常：" + e.getMessage());
        }
    }

    private TodoCreateResult parseCreateResponse(String title, String stdout) {
        if (stdout == null || stdout.trim().isEmpty()) {
            return TodoCreateResult.fail("dws 返回为空");
        }
        try {
            JsonNode root = json.readTree(stdout.trim());
            if (root.has("success") && !root.get("success").asBoolean()) {
                String err = root.has("error") ? root.get("error").asText() : stdout;
                return TodoCreateResult.fail("dws：" + err);
            }
            JsonNode body = root.has("body") ? root.get("body") : root;
            String taskId = firstText(body, "todoTaskId", "taskId", "id");
            String msg = taskId != null
                ? "已创建待办（dws）：**" + title + "**\n任务 ID：`" + taskId + "`"
                : "已创建待办（dws）：**" + title + "**";
            return TodoCreateResult.ok(taskId, msg);
        } catch (Exception e) {
            log.warn("dws JSON parse failed, raw={}", stdout.length() > 200 ? stdout.substring(0, 200) : stdout);
            if (stdout.contains("success") && stdout.contains("true")) {
                return TodoCreateResult.ok(null, "已创建待办（dws）：**" + title + "**");
            }
            return TodoCreateResult.fail("dws 返回解析失败，请检查是否已 dws auth login");
        }
    }

    private static String firstText(JsonNode node, String... fields) {
        for (String f : fields) {
            if (node.has(f) && !node.get(f).isNull()) {
                return node.get(f).asText();
            }
        }
        return null;
    }

    private static String formatDue(long dueTimeMs) {
        return Instant.ofEpochMilli(dueTimeMs).atZone(ZONE).format(ISO_OFFSET);
    }

    private String formatDwsError(ProcessResult result) {
        String err = result.stderr != null ? result.stderr.trim() : "";
        if (err.contains("AUTH") || err.contains("Token") || err.contains("auth login")) {
            return "dws 未登录或 Token 过期。请在运行服务的机器上执行：dws auth login";
        }
        if (err.length() > 300) {
            err = err.substring(0, 300) + "...";
        }
        return err.isEmpty() ? "dws 创建待办失败，见服务日志" : "dws：" + err;
    }

    private int runCommand(List<String> command, int timeoutSec) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(command);
        applyEnv(pb);
        Process p = pb.start();
        boolean finished = p.waitFor(timeoutSec, TimeUnit.SECONDS);
        if (!finished) {
            p.destroyForcibly();
            throw new IllegalStateException("dws 命令超时");
        }
        return p.exitValue();
    }

    private ProcessResult runCommandWithOutput(List<String> command, int timeoutSec) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(command);
        applyEnv(pb);
        Process p = pb.start();
        Charset cs = Charset.defaultCharset();
        StringBuilder out = new StringBuilder();
        StringBuilder err = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), cs))) {
                String line;
                while ((line = br.readLine()) != null) {
                    out.append(line).append('\n');
                }
            } catch (Exception ignored) {
            }
        });
        Thread errReader = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getErrorStream(), cs))) {
                String line;
                while ((line = br.readLine()) != null) {
                    err.append(line).append('\n');
                }
            } catch (Exception ignored) {
            }
        });
        reader.start();
        errReader.start();
        boolean finished = p.waitFor(timeoutSec, TimeUnit.SECONDS);
        if (!finished) {
            p.destroyForcibly();
            throw new IllegalStateException("dws 命令超时（" + timeoutSec + "s）");
        }
        reader.join(5000);
        errReader.join(5000);
        return new ProcessResult(p.exitValue(), out.toString().trim(), err.toString().trim());
    }

    /** Resolved path for config / explicit dws commands. */
    public String executablePath() {
        return executable();
    }

    private void applyEnv(ProcessBuilder pb) {
        Map<String, String> env = pb.environment();
        if (props.getClientId() != null && !props.getClientId().isEmpty()) {
            env.put("DWS_CLIENT_ID", props.getClientId());
        }
        if (props.getClientSecret() != null && !props.getClientSecret().isEmpty()) {
            env.put("DWS_CLIENT_SECRET", props.getClientSecret());
        }
        appendNpmToPathIfWindows(env);
    }

    private static void appendNpmToPathIfWindows(Map<String, String> env) {
        String os = System.getProperty("os.name", "");
        if (!os.toLowerCase().contains("win")) {
            return;
        }
        String appData = System.getenv("APPDATA");
        if (appData == null) {
            return;
        }
        String npmBin = appData + "\\npm";
        String pathKey = env.containsKey("Path") ? "Path" : "PATH";
        String path = env.getOrDefault(pathKey, System.getenv(pathKey));
        if (path != null && path.toLowerCase().contains(npmBin.toLowerCase())) {
            return;
        }
        String merged = path == null || path.isEmpty() ? npmBin : npmBin + ";" + path;
        env.put(pathKey, merged);
    }

    private static List<String> listOf(String... items) {
        List<String> list = new ArrayList<>();
        for (String item : items) {
            list.add(item);
        }
        return list;
    }

    private static final class ProcessResult {
        final int exitCode;
        final String stdout;
        final String stderr;

        ProcessResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
