package com.dingtalk.assistant.tool;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Demo 工具集（模拟数据）：天气、时间、知识库。
 * <p>供 {@link com.dingtalk.assistant.agent.DirectReplyAgent} 规则匹配后调用。</p>
 */
public class Tools {

    private static final Map<String, Map<String, Object>> WEATHER_DB;

    static {
        WEATHER_DB = new HashMap<>();
        WEATHER_DB.put("beijing", buildWeather(28, "Sunny", 45, "N 3m/s"));
        WEATHER_DB.put("shanghai", buildWeather(25, "Cloudy", 72, "SE 4m/s"));
        WEATHER_DB.put("guangzhou", buildWeather(32, "Thunderstorms", 85, "S 2m/s"));
        WEATHER_DB.put("tokyo", buildWeather(23, "Clear", 55, "S 4m/s"));
        WEATHER_DB.put("london", buildWeather(17, "Drizzle", 78, "SW 6m/s"));
    }

    private static Map<String, Object> buildWeather(int temp, String cond, int humidity, String wind) {
        Map<String, Object> w = new HashMap<>();
        w.put("temp", temp);
        w.put("condition", cond);
        w.put("humidity", humidity);
        w.put("wind", wind);
        return w;
    }

    private static final Map<String, String> KNOWLEDGE_BASE;

    static {
        KNOWLEDGE_BASE = new HashMap<>();
        KNOWLEDGE_BASE.put("dingtalk", "DingTalk is Alibaba's enterprise communication platform.");
        KNOWLEDGE_BASE.put("ai", "AI is the simulation of human intelligence by machines.");
        KNOWLEDGE_BASE.put("python", "Python is an interpreted high-level programming language.");
    }

    private static final Random RAND = new Random();

    /** 查询城市天气（内置城市用固定数据，其余随机生成）。 */
    public static ToolResult getWeather(String city) {
        Map<String, Object> data = WEATHER_DB.get(city.toLowerCase());
        if (data == null) {
            Map<String, Object> randomWeather = new HashMap<>();
            randomWeather.put("temp", 15 + RAND.nextInt(20));
            randomWeather.put("condition", "Fair");
            randomWeather.put("humidity", 30 + RAND.nextInt(60));
            randomWeather.put("wind", "Variable");
            data = randomWeather;
        }
        Map<String, Object> result = new HashMap<>(data);
        result.put("city", city);
        return ToolResult.ok(result);
    }

    /** 返回当前日期与时间（系统时区）。 */
    public static ToolResult getCurrentTime() {
        Instant now = Instant.now();
        Map<String, Object> data = new HashMap<>();
        data.put("datetime", now.toString());
        data.put("date", now.toString().substring(0, 10));
        data.put("time", now.toString().substring(11, 19));
        return ToolResult.ok(data);
    }

    /** 简易关键词知识库检索（demo 模拟数据）。 */
    public static ToolResult searchKnowledgeBase(String query) {
        String q = query.toLowerCase();
        List<Map<String, Object>> results = KNOWLEDGE_BASE.entrySet().stream()
            .filter(e -> q.contains(e.getKey()))
            .map(e -> {
                Map<String, Object> m = new HashMap<>();
                m.put("title", e.getKey());
                m.put("content", e.getValue());
                return m;
            })
            .collect(Collectors.toList());
        Map<String, Object> data = new HashMap<>();
        data.put("query", query);
        data.put("results", results);
        return ToolResult.ok(data);
    }
}
