package com.dingtalk.assistant.workflow;

import com.dingtalk.assistant.dingtalk.DingTalkApiClient;
import com.dingtalk.assistant.model.CardButton;
import com.dingtalk.assistant.model.SessionState;
import com.dingtalk.assistant.store.AssistantStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * 多轮交互工作流引擎（卡片按钮驱动）。
 * <p>当前内置「短信故障排查」等 demo 流程，供 {@link com.dingtalk.assistant.agent.WorkflowAgent} 使用。</p>
 */
@Slf4j
@Component
public class WorkflowEngine {

    private final Map<String, WorkflowDefinition> definitions = new LinkedHashMap<>();
    private final AssistantStore store;

    public WorkflowEngine(AssistantStore store) {
        this.store = store;
        registerDefaults();
    }

    /** Register built-in workflows. */
    private void registerDefaults() {
        // SMS troubleshooting workflow
        List<String> smsTriggers = Arrays.asList(
            "短信发送失败", "短信失败", "发不出短信", "短信问题",
            "短信报错", "短信错误", "短信异常", "短信怎么发"
        );

        Map<String, WorkflowStep> smsSteps = new LinkedHashMap<>();

        smsSteps.put("select_type", new WorkflowStep(
            "select_type",
            "短信发送失败可能有以下原因，请选择您遇到的具体情况：",
            false,
            Arrays.asList(
                new CardButton("balance_insufficient", "账户余额不足", "default"),
                new CardButton("signature_not_filed", "短信签名未报备", "default"),
                new CardButton("template_rejected", "短信模板审核失败", "default"),
                new CardButton("blacklist_blocked", "号码被黑名单拦截", "default"),
                new CardButton("other_error", "其他错误提示", "default")
            ),
            buildMap(
                "balance_insufficient", "guide_balance",
                "signature_not_filed", "guide_signature",
                "template_rejected", "guide_template",
                "blacklist_blocked", "guide_blacklist",
                "other_error", "guide_other"
            ),
            false
        ));

        smsSteps.put("guide_balance", new WorkflowStep(
            "guide_balance",
            "【账户余额不足】处理步骤：\n\n" +
            "1. 登录控制台 → 费用中心 → 账户余额\n" +
            "2. 如余额为 0 或不足，点击「充值」\n" +
            "3. 选择充值金额，完成支付\n" +
            "4. 充值成功后等待 1-2 分钟到账\n" +
            "5. 重新发送短信\n\n" +
            "> 充值后通常实时到账，如果超过 5 分钟未到账请联系客服。",
            false,
            Arrays.asList(
                new CardButton("resolved", "已解决，谢谢", "primary"),
                new CardButton("still_issue", "仍有问题", "danger")
            ),
            buildMap("resolved", "_end_resolved", "still_issue", "_transfer_human"),
            false
        ));

        smsSteps.put("guide_signature", new WorkflowStep(
            "guide_signature",
            "【短信签名未报备】处理步骤：\n\n" +
            "1. 登录控制台 → 短信 → 签名管理\n" +
            "2. 点击「新增签名」\n" +
            "3. 填写签名信息（企业签名需上传营业执照）\n" +
            "4. 提交审核（通常 2 小时内完成）\n" +
            "5. 审核通过后即可使用新签名发送\n\n" +
            "> 个人签名与账号绑定，企业签名需提交企业资质。",
            false,
            Arrays.asList(
                new CardButton("resolved", "已解决，谢谢", "primary"),
                new CardButton("still_issue", "仍有问题", "danger")
            ),
            buildMap("resolved", "_end_resolved", "still_issue", "_transfer_human"),
            false
        ));

        smsSteps.put("guide_template", new WorkflowStep(
            "guide_template",
            "【短信模板审核失败】处理步骤：\n\n" +
            "1. 登录控制台 → 短信 → 模板管理\n" +
            "2. 查看审核失败原因（在模板详情页）\n" +
            "3. 根据驳回原因修改模板内容\n" +
            "   - 变量格式不对：检查 ${xxx} 占位符\n" +
            "   - 内容含违禁词：删除营销类或敏感词汇\n" +
            "4. 重新提交审核\n\n" +
            "> 模板审核通常在 2 小时内完成。",
            false,
            Arrays.asList(
                new CardButton("resolved", "已解决，谢谢", "primary"),
                new CardButton("still_issue", "仍有问题", "danger")
            ),
            buildMap("resolved", "_end_resolved", "still_issue", "_transfer_human"),
            false
        ));

        smsSteps.put("guide_blacklist", new WorkflowStep(
            "guide_blacklist",
            "【号码被黑名单拦截】处理步骤：\n\n" +
            "1. 登录控制台 → 短信 → 黑名单管理\n" +
            "2. 查看被拦截的号码列表\n" +
            "3. 如确认号码正常，可手动移除黑名单\n" +
            "4. 如需批量移除，联系客服处理\n" +
            "5. 移除后重新发送短信\n\n" +
            "> 号码被投诉或高频率发送会触发自动拦截。",
            false,
            Arrays.asList(
                new CardButton("resolved", "已解决，谢谢", "primary"),
                new CardButton("still_issue", "仍有问题", "danger")
            ),
            buildMap("resolved", "_end_resolved", "still_issue", "_transfer_human"),
            false
        ));

        smsSteps.put("guide_other", new WorkflowStep(
            "guide_other",
            "收到您的反馈。请详细描述您看到的错误提示或错误码，以便我们更准确地帮您排查问题。",
            true,
            Collections.<CardButton>emptyList(),
            Collections.<String, String>emptyMap(),
            true
        ));

        smsSteps.put("_end_resolved", new WorkflowStep(
            "_end_resolved",
            "很高兴能帮到您！如有其他问题随时找我。",
            false,
            Collections.<CardButton>emptyList(),
            Collections.<String, String>emptyMap(),
            true
        ));

        smsSteps.put("_transfer_human", new WorkflowStep(
            "_transfer_human",
            "已将您的问题转接人工客服，请稍等。\n\n" +
            "如需加急处理，也可直接拨打客服热线。",
            false,
            Collections.<CardButton>emptyList(),
            Collections.<String, String>emptyMap(),
            true
        ));

        register(new WorkflowDefinition("sms_troubleshoot", smsTriggers, smsSteps, "select_type"));
    }

    public void register(WorkflowDefinition def) {
        definitions.put(def.workflowId(), def);
        log.info("Workflow registered: {} (triggers={})", def.workflowId(), def.triggerKeywords());
    }

    /** Check if any workflow trigger matches the user text. Returns workflowId or null. */
    public String matchTrigger(String text) {
        String lower = text.toLowerCase();
        for (WorkflowDefinition def : definitions.values()) {
            for (String kw : def.triggerKeywords()) {
                if (lower.contains(kw.toLowerCase())) {
                    return def.workflowId();
                }
            }
        }
        return null;
    }

    /** Get the definition for a workflow. */
    public WorkflowDefinition get(String workflowId) {
        return definitions.get(workflowId);
    }

    /** Resolve next step after a button click. */
    public WorkflowStep resolveNext(WorkflowDefinition def, String currentStepId, String buttonKey) {
        WorkflowStep step = def.getStep(currentStepId);
        if (step == null) return null;
        Map<String, String> routing = step.nextStep();
        String nextStepId = routing.get(buttonKey);
        if (nextStepId == null) return null;
        return def.getStep(nextStepId);
    }

    private static Map<String, String> buildMap(String... kvPairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < kvPairs.length; i += 2) {
            map.put(kvPairs[i], kvPairs[i + 1]);
        }
        return map;
    }
}
