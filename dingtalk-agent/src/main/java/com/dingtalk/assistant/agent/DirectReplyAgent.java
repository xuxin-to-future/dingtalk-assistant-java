package com.dingtalk.assistant.agent;

import com.dingtalk.assistant.model.AgentResult;
import com.dingtalk.assistant.model.InboundEvent;
import com.dingtalk.assistant.tool.ToolResult;
import com.dingtalk.assistant.tool.Tools;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 规则型对话 Agent（未配置 LLM API Key 时的兜底）。
 * <p>支持天气、时间、知识库、问候等关键词匹配。</p>
 */
public class DirectReplyAgent implements Agent {

    private static final Pattern WEATHER_CN = Pattern.compile(
        "(?<city>[\\u4e00-\\u9fff]{2,4})\\s*(?:的|今天|明天|现在)?\\s*(?:天气|气温|温度|下雨|冷不冷|热不热)");
    private static final Pattern WEATHER_EN = Pattern.compile(
        "(?:weather|temperature)\\s+(?:in|at|for)?\\s*(?<city>[a-zA-Z\\s]+?)(?:\\?|$)",
        Pattern.CASE_INSENSITIVE);

    private static final Set<String> TIME_WORDS = new HashSet<>(Arrays.asList(
        "time", "几点", "时间", "日期", "星期几", "现在几点"));
    private static final Set<String> KB_TRIGGERS = new HashSet<>(Arrays.asList(
        "什么是", "是什么", "介绍一下", "解释", "what is"));
    private static final Set<String> GREETINGS = new HashSet<>(Arrays.asList(
        "你好", "hello", "hi", "嗨"));
    private static final Set<String> THANKS = new HashSet<>(Arrays.asList(
        "谢谢", "感谢", "thanks", "thank"));
    private static final Set<String> BYE = new HashSet<>(Arrays.asList(
        "再见", "拜拜", "bye", "goodbye"));

    /**
     * 按优先级匹配意图：天气 → 时间 → 知识库 → 寒暄 → 帮助 → 默认回显。
     */
    @Override
    public AgentResult run(InboundEvent event) {
        String text = event.text().trim();
        String lower = text.toLowerCase();

        // 1. 天气查询
        String wm = cnOrEn(WEATHER_CN, WEATHER_EN, text, lower);
        if (wm != null) {
            ToolResult r = Tools.getWeather(wm);
            return AgentResult.reply(String.format(
                "=== %s Weather ===\n  Temp: %s\n  Condition: %s\n  Humidity: %s%%\n  Wind: %s",
                r.data().get("city"), r.data().get("temp"), r.data().get("condition"),
                r.data().get("humidity"), r.data().get("wind")));
        }

        // 2. 当前时间
        if (matchesAny(lower, TIME_WORDS)) {
            ToolResult r = Tools.getCurrentTime();
            return AgentResult.reply(String.format(
                "=== Current Time ===\n  Date: %s\n  Time: %s", r.data().get("date"), r.data().get("time")));
        }

        // 3. 知识库检索
        if (matchesAny(lower, KB_TRIGGERS)) {
            ToolResult r = Tools.searchKnowledgeBase(text);
            @SuppressWarnings("unchecked")
            List<Object> results = (List<Object>) r.data().get("results");
            if (results.isEmpty()) return AgentResult.reply("No info found for: " + text);
            StringBuilder sb = new StringBuilder("=== KB Results ===\n");
            for (Object item : results) {
                @SuppressWarnings("unchecked")
                java.util.Map<String, Object> m = (java.util.Map<String, Object>) item;
                sb.append("  * ").append(m.get("title")).append(": ").append(m.get("content")).append("\n");
            }
            return AgentResult.reply(sb.toString());
        }

        // 4. 寒暄
        if (exactMatch(lower, GREETINGS))
            return AgentResult.reply("Hello! I'm your AI assistant. How can I help?");
        if (matchesAny(lower, THANKS))
            return AgentResult.reply("You're welcome!");
        if (matchesAny(lower, BYE))
            return AgentResult.reply("Goodbye!");

        // 5. 帮助
        if (matchesAny(lower, new HashSet<>(Arrays.asList("help", "帮助", "?"))))
            return AgentResult.reply("Try: weather, time, knowledge queries, or just chat.");

        // 6. 默认回显
        return AgentResult.reply("Received: " + text + "\nType 'help' for what I can do.");
    }

    private static String cnOrEn(Pattern cn, Pattern en, String text, String lower) {
        java.util.regex.Matcher m = cn.matcher(text);
        if (m.find()) return m.group("city").trim();
        m = en.matcher(lower);
        if (m.find()) return m.group("city").trim();
        return null;
    }

    private static boolean matchesAny(String text, Set<String> words) {
        for (String w : words) {
            if (text.contains(w)) return true;
        }
        return false;
    }

    private static boolean exactMatch(String text, Set<String> words) {
        return words.contains(text);
    }
}
