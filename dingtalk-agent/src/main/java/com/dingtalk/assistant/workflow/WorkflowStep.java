package com.dingtalk.assistant.workflow;

import com.dingtalk.assistant.model.CardButton;

import java.util.List;
import java.util.Map;

/** One step in a multi-turn workflow. */
public class WorkflowStep {
    private final String stepId;
    private final String content;          // static text or LLM prompt
    private final boolean useLlm;          // if true, content is sent to LLM to generate reply
    private final List<CardButton> buttons;
    private final Map<String, String> nextStep;  // buttonKey → nextStepId
    private final boolean terminal;

    public WorkflowStep(String stepId, String content, boolean useLlm,
                        List<CardButton> buttons, Map<String, String> nextStep, boolean terminal) {
        this.stepId = stepId;
        this.content = content;
        this.useLlm = useLlm;
        this.buttons = buttons;
        this.nextStep = nextStep;
        this.terminal = terminal;
    }

    public String stepId() { return stepId; }
    public String content() { return content; }
    public boolean useLlm() { return useLlm; }
    public List<CardButton> buttons() { return buttons; }
    public Map<String, String> nextStep() { return nextStep; }
    public boolean terminal() { return terminal; }
}
