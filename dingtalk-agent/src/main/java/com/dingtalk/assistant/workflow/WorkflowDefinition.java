package com.dingtalk.assistant.workflow;

import java.util.List;
import java.util.Map;

/** Full definition of a multi-turn interactive workflow. */
public class WorkflowDefinition {
    private final String workflowId;
    private final List<String> triggerKeywords;
    private final Map<String, WorkflowStep> steps;
    private final String entryStep;

    public WorkflowDefinition(String workflowId, List<String> triggerKeywords,
                               Map<String, WorkflowStep> steps, String entryStep) {
        this.workflowId = workflowId;
        this.triggerKeywords = triggerKeywords;
        this.steps = steps;
        this.entryStep = entryStep;
    }

    public String workflowId() { return workflowId; }
    public List<String> triggerKeywords() { return triggerKeywords; }
    public Map<String, WorkflowStep> steps() { return steps; }
    public String entryStep() { return entryStep; }
    public WorkflowStep getStep(String stepId) { return steps.get(stepId); }
}
