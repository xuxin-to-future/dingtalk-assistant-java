package com.dingtalk.assistant.model;

import lombok.Data;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Data
public class SessionState {
    private String sessionKey;
    private List<Map<String, String>> messages = new ArrayList<>();
    private String handoffStatus = "active";
    private String ticketId;
    private Instant updatedAt = Instant.now();

    // Multi-turn workflow state
    private String activeWorkflowId;
    private String currentStepId;
    private Map<String, String> workflowData = new HashMap<>();

    public SessionState() {
    }

    public SessionState(String sessionKey) {
        this.sessionKey = sessionKey;
    }

    public void append(String role, String content) {
        Map<String, String> msg = new HashMap<>();
        msg.put("role", role);
        msg.put("content", content);
        messages.add(msg);
        updatedAt = Instant.now();
    }
}
