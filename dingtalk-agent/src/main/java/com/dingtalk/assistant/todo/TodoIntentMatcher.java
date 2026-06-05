package com.dingtalk.assistant.todo;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从用户文本识别「创建待办」意图（对齐 dws todo.md）。
 * <p>支持多种中文/英文句式，并解析截止时间、优先级。</p>
 */
public final class TodoIntentMatcher {

    private static final Pattern[] CREATE_PATTERNS = new Pattern[] {
        Pattern.compile("(?:帮我)?(?:创建|新建|加个|记个|添加)(?:一个)?待办[：:\\s]+(.+)", Pattern.CASE_INSENSITIVE),
        Pattern.compile("(?:帮我)?(?:创建|新建)(?:一个)?TODO[：:\\s]+(.+)", Pattern.CASE_INSENSITIVE),
        Pattern.compile("^/todo\\s+(.+)", Pattern.CASE_INSENSITIVE),
        Pattern.compile("^todo[：:\\s]+(.+)", Pattern.CASE_INSENSITIVE),
    };

    private static final Pattern DUE_DATE = Pattern.compile(
        "(\\d{4})-(\\d{1,2})-(\\d{1,2})(?:[T\\s](\\d{1,2}):(\\d{2}))?");
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private TodoIntentMatcher() {
    }

    /**
     * 匹配待办创建意图。
     *
     * @return 匹配成功返回 TodoIntent；否则 null
     */
    public static TodoIntent match(String text) {
        if (text == null || text.trim().isEmpty()) {
            return null;
        }
        String trimmed = text.trim();
        for (Pattern pattern : CREATE_PATTERNS) {
            Matcher m = pattern.matcher(trimmed);
            if (m.find()) {
                return buildIntent(trimmed, m.group(1).trim());
            }
        }
        return null;
    }

    /** 从捕获组构建意图，剥离引号并解析优先级/截止时间。 */
    private static TodoIntent buildIntent(String fullText, String rawTitle) {
        String title = rawTitle;
        if ((title.startsWith("\"") && title.endsWith("\""))
            || (title.startsWith("'") && title.endsWith("'"))) {
            title = title.substring(1, title.length() - 1).trim();
        }
        Integer priority = parsePriority(fullText);
        Long dueTimeMs = parseDueTime(fullText);
        if (title.isEmpty()) {
            return null;
        }
        return new TodoIntent(title, priority, dueTimeMs);
    }

    /** 从全文关键词推断优先级（10/20/30/40）。 */
    private static Integer parsePriority(String text) {
        String lower = text.toLowerCase();
        if (lower.contains("非常紧急") || lower.contains("紧急")) {
            return 40;
        }
        if (lower.contains("较高") || lower.contains("高优先级")) {
            return 30;
        }
        if (lower.contains("较低") || lower.contains("低优先级")) {
            return 10;
        }
        return 20;
    }

    /** 解析 yyyy-MM-dd 或「明天」「后天」为截止时间戳。 */
    private static Long parseDueTime(String text) {
        Matcher m = DUE_DATE.matcher(text);
        if (m.find()) {
            int year = Integer.parseInt(m.group(1));
            int month = Integer.parseInt(m.group(2));
            int day = Integer.parseInt(m.group(3));
            int hour = m.group(4) != null ? Integer.parseInt(m.group(4)) : 18;
            int minute = m.group(5) != null ? Integer.parseInt(m.group(5)) : 0;
            LocalDateTime dt = LocalDateTime.of(year, month, day, hour, minute);
            return dt.atZone(ZONE).toInstant().toEpochMilli();
        }
        LocalDate today = LocalDate.now(ZONE);
        if (text.contains("明天")) {
            return today.plusDays(1).atTime(18, 0).atZone(ZONE).toInstant().toEpochMilli();
        }
        if (text.contains("后天")) {
            return today.plusDays(2).atTime(18, 0).atZone(ZONE).toInstant().toEpochMilli();
        }
        return null;
    }
}
