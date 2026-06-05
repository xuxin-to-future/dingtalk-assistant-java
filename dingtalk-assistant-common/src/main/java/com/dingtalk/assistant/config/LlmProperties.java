package com.dingtalk.assistant.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "spring.ai.openai")
public class LlmProperties {
    private String apiKey;
    private String baseUrl = "https://api.openai.com";
    private ChatOptions chat = new ChatOptions();

    @Data
    public static class ChatOptions {
        private String model = "gpt-4o";
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.trim().isEmpty();
    }
}
