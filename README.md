# DingTalk AI Assistant (Java)

Spring Boot 2.7.18 / Java 8 implementation of a DingTalk bot with AI Card streaming.

## 多轮交互式会话 — 实现方案

### 1. 概述

当前已实现单轮 LLM 回复（流式 AI Card）。需要扩展为**多轮交互式会话**：用户提出问题后，机器人回复交互式卡片（含按钮选项），用户点击按钮后进入下一轮引导。

**典型场景（短信发送失败排查）：**

```
用户: 短信发送失败怎么办？
  → 机器人: [卡片] 请选择失败类型
              [按钮1: 余额不足] [按钮2: 签名未报备]
              [按钮3: 模板审核失败] [按钮4: 黑名单拦截]
  → 用户点击 "余额不足"
  → 机器人: [卡片] 请按以下步骤操作：
              1. 登录控制台 → 费用中心 → 充值
              2. 确认账户余额 > 0
              3. 重新发送短信
              [按钮: 已解决] [按钮: 仍有问题]
  → 用户点击 "仍有问题"
  → 机器人: 转接人工客服...
```

### 2. 架构设计

```
                          ┌──────────────────────┐
                          │   DingTalk Stream     │
                          │   (WebSocket)         │
                          └──────┬───────────────┘
                                 │
              ┌──────────────────┼──────────────────┐
              │                  │                  │
         TOPIC_ROBOT        TOPIC_CARD          SYSTEM
    /v1.0/im/bot/       /v1.0/card/         (ping/registered)
    messages/get        instances/callback
              │                  │
              ▼                  ▼
     DingTalkGateway      CardCallbackHandler
              │                  │
              ▼                  ▼
       InboundEvent        CardActionEvent
              │                  │
              ▼                  ▼
         AgentRouter       WorkflowRouter
              │                  │
              ▼                  ▼
        LlmStreamAgent    WorkflowEngine
              │                  │
              ▼                  ▼
        AI Card (流式)     Interactive Card
                           (按钮 + 状态机)
```

### 3. 新增/修改组件

#### 3.1 新增 `TOPIC_CARD` 回调处理

**文件：** `StreamConstants.java`

```java
// 新增常量
public static final String TOPIC_CARD = "/v1.0/card/instances/callback";
```

**文件：** `DingTalkStreamClient.java`

在 `handleCallback()` 中增加对 `TOPIC_CARD` 的 dispatch：

```java
if (TOPIC_ROBOT.equals(topic)) {
    onMessage.accept(new RawDingTalkCallback(...));
} else if (TOPIC_CARD.equals(topic)) {
    onCardAction.accept(new RawCardCallback(...));
}
```

同时注册卡片回调订阅（`registerStream()` 中订阅 `TOPIC_CARD`）：

```java
"subscriptions", List.of(
    Map.of("type", "EVENT", "topic", "*"),
    Map.of("type", "CALLBACK", "topic", TOPIC_ROBOT),
    Map.of("type", "CALLBACK", "topic", TOPIC_CARD)   // 新增
)
```

**新增文件：** `model/CardActionEvent.java`

```java
public final class CardActionEvent {
    String cardInstanceId;   // 卡片实例 ID
    String outTrackId;       // 等同于 cardInstanceId
    String userId;           // 点击用户 staffId
    String conversationId;   // 会话 ID
    String callbackKey;      // 按钮标识 (如 "balance_insufficient")
    Map<String, String> userInput;  // 用户输入值 (如有表单)
    Map<String, Object> raw; // 原始回调数据
}
```

**新增文件：** `gateway/CardCallbackHandler.java`

- 解析卡片回调数据
- 构建 `CardActionEvent`
- 通过队列或直接调用 `WorkflowEngine` 处理

#### 3.2 交互式卡片创建

**文件：** `DingTalkApiClient.java`

新增方法 `createInteractiveCard()`：

```java
public Map<String, Object> createInteractiveCard(
    Map<String, String> target,
    String robotCode,
    String title,
    List<CardButton> buttons
)
```

**新增文件：** `model/CardButton.java`

```java
public class CardButton {
    String key;       // 回调标识
    String label;     // 按钮文案
    String type;      // "primary" | "default" | "danger"
}
```

交互式卡片与流式 AI Card 的区别：
- 不使用 `callbackType: "STREAM"`，而是 `callbackType: "CALLBACK"`
- `cardData` 中包含按钮组件定义
- 使用 DingTalk 卡片模板支持的 `ActionList` 或 `ButtonList` 组件

参考 `connector` 项目中的卡片模板：按钮数据放在 `cardData.cardParamMap` 中，使用特定的 key（如 `actionList`）定义按钮组。

#### 3.3 多轮工作流引擎

**新增文件：** `workflow/WorkflowEngine.java`

```
WorkflowEngine
  └── Map<String, WorkflowDefinition>  // workflowId → 定义
  └── resolve(userText/buttonKey, sessionState) → nextStep
```

**新增文件：** `workflow/WorkflowDefinition.java`

```java
public class WorkflowDefinition {
    String workflowId;                        // "sms_troubleshoot"
    List<String> triggerKeywords;             // ["短信发送失败", "短信失败", "发不出短信"]
    Map<String, WorkflowStep> steps;          // stepId → step
    String entryStep;                         // 入口 step ID
}
```

**新增文件：** `workflow/WorkflowStep.java`

```java
public class WorkflowStep {
    String stepId;                // "select_failure_type"
    String prompt;                // LLM prompt 或静态文案
    List<CardButton> buttons;     // 选项按钮
    Map<String, String> nextStep; // buttonKey → nextStepId
    boolean terminal;             // 是否是终态
    String llmInstruction;        // 附加指令 (可选，让 LLM 生成具体回复)
}
```

#### 3.4 Session 状态扩展

**文件：** `model/SessionState.java`

新增字段：

```java
String activeWorkflowId;          // 当前活跃的工作流 ID
String currentStepId;             // 当前步骤
Map<String, String> workflowData; // 工作流收集的数据 (如 {failureType: "余额不足"})
```

#### 3.5 路由改造

**文件：** `gateway/AgentRouter.java`

```java
public RouteDecision resolve(String text, ConversationType type, String senderStaffId) {
    // 1. 先检查用户是否处于活跃工作流中
    if (sessionManager.hasActiveWorkflow(senderStaffId, conversationId)) {
        return new RouteDecision("workflow-engine", AgentType.WORKFLOW);
    }
    
    // 2. 检查文本是否触发某个工作流入门
    String workflowId = workflowEngine.matchTrigger(text);
    if (workflowId != null) {
        return new RouteDecision(workflowId, AgentType.WORKFLOW);
    }
    
    // 3. 现有路由逻辑...
}
```

#### 3.6 Agent Service 扩展

**文件：** `agent/AgentService.java`

在 `processEvent()` 的 switch 中增加：

```java
case WORKFLOW:
    result = workflowAgent.run(event);
    break;
```

**新增文件：** `agent/WorkflowAgent.java`

```java
public class WorkflowAgent implements Agent {
    @Override
    public AgentResult run(InboundEvent event) {
        // 1. 如果是按钮回调 → 获取 buttonKey，查找 next step
        // 2. 如果是文本触发 → 匹配 keyword，进入 entry step
        // 3. 执行当前 step（生成卡片 / 调用 LLM）
        // 4. 返回交互式卡片
    }
}
```

### 4. 数据流（短信排查场景）

```
┌─ 第1轮 ───────────────────────────────────────┐
│                                               │
│ User: "短信发送失败怎么办？"                    │
│   → AgentRouter: 匹配 trigger keyword          │
│   → WorkflowAgent: 创建 sms_troubleshoot 会话   │
│   → 返回交互式卡片:                             │
│     "请选择失败类型"                             │
│     [余额不足] [签名未报备]                      │
│     [模板审核失败] [黑名单拦截]                   │
│                                               │
├─ 第2轮 (用户点击按钮) ─────────────────────────┤
│                                               │
│ DingTalk → WebSocket CALLBACK (TOPIC_CARD)     │
│   → CardCallbackHandler: 解析 buttonKey        │
│     buttonKey = "balance_insufficient"         │
│   → WorkflowEngine: step → "balance_guide"     │
│   → WorkflowAgent: 生成引导卡片                 │
│     "请按以下步骤操作：...                       │
│     [已解决] [仍有问题]"                         │
│                                               │
├─ 第3轮 (用户点击 "仍有问题") ──────────────────┤
│                                               │
│   → WorkflowEngine: step → "transfer_human"    │
│   → WorkflowAgent: 转人工 / 生成工单            │
│                                               │
└───────────────────────────────────────────────┘
```

### 5. 实现步骤

| 序号 | 任务 | 涉及文件 | 预估工作量 |
|------|------|---------|-----------|
| 1 | **卡回调接收** | `StreamConstants`, `DingTalkStreamClient`, `CardActionEvent`, `CardCallbackHandler` | 小 |
| 2 | **交互式卡片 API** | `DingTalkApiClient`, `CardButton` | 中 |
| 3 | **Session 状态扩展** | `SessionState`, `SessionManager` | 小 |
| 4 | **工作流引擎** | `WorkflowEngine`, `WorkflowDefinition`, `WorkflowStep` | 中 |
| 5 | **WorkflowAgent** | `WorkflowAgent` | 中 |
| 6 | **路由改造** | `AgentRouter`, `AgentService` | 小 |
| 7 | **短信排查工作流定义** | `SmsTroubleshootWorkflow` (配置/JSON) | 小 |
| 8 | **联调测试** | 全链路 | 中 |

### 6. Connector 项目对照

深入分析 `dingtalk-openclaw-connector` 后的关键发现：

| 能力 | connector 项目 | 本项目 | 结论 |
|------|---------------|--------|------|
| AI Card 流式回复 | ✅ `callbackType: "STREAM"` | ✅ 已实现 | 完全一致 |
| 卡片按钮/交互 | ❌ 未实现 | ❌ 未实现 | 需全新开发 |
| `TOPIC_CARD` 订阅 | ❌ 仅订阅 `TOPIC_ROBOT` | ❌ 仅订阅 `TOPIC_ROBOT` | 需新增 |
| 会话隔离 | ✅ `buildSessionContext` + `sessionPeerId` | ✅ `SessionManager` + `sessionKey` | 模式一致 |
| 消息队列串行化 | ✅ `Map<sessionPeerId:agentId, Promise>` | ✅ `ConcurrentHashMap<sessionKey, ReentrantLock>` | 模式一致 |
| 排队 ACK | ✅ `QUEUE_BUSY_ACK_PHRASES` | ❌ 仅 async ACK | **可复用** |
| 空回复兜底 | ✅ `pickEmptyReplyFallbackText` | ✅ `ReplyEnhancements` 中已有 | 一致 |
| 新会话命令 | ✅ `/new /reset /clear 新会话...` | ❌ 未实现 | **可复用** |

**结论：交互式卡片按钮 + 卡片回调是 connector 也未实现的新能力，需要从零构建。**

### 7. 修正后的实现方案

connector 没有交互卡片按钮的前例，因此采用**分阶段渐进式**策略：

#### Phase 1：LLM 驱动的多轮会话（不依赖按钮）

**思路：** 把多轮会话的能力交给 LLM 自己处理。将对话历史注入 prompt，LLM 自然地进行追问和引导，用户通过文本回复推进对话。

```
用户: 短信发送失败怎么办
LLM:  短信发送失败可能有以下几种原因：
      1. 账户余额不足
      2. 短信签名未报备
      3. 短信模板审核失败
      4. 号码被黑名单拦截
      请问您遇到的是哪种情况？可以告诉我具体错误提示。

用户: 余额不足
LLM:  余额不足的处理步骤：...
```

**需要改动：**
1. `SessionState` 已有 `messages` 列表 — 扩充对话历史注入 LLM prompt
2. `LlmStreamAgent` 的 `SYSTEM_PROMPT` 增加多轮对话指令
3. 新增 `/new` `/reset` 命令支持（清空会话历史）

**优点：** 零新增 API、不改 DingTalk 集成层、完全复用现有架构
**缺点：** 没有按钮，体验不如交互式卡片

#### Phase 2：交互式卡片按钮（需要时再实现）

**需要全新开发的内容：**

1. **订阅 `TOPIC_CARD`**
   - `StreamConstants.TOPIC_CARD = "/v1.0/card/instances/callback"`
   - `DingTalkStreamClient` 订阅该 topic
   - `DingTalkApiClient.registerStream()` 中增加订阅项
   - 新增 `CardActionEvent` model + `CardCallbackHandler`

2. **创建带按钮的卡片**
   - 需要支持按钮组件的卡片模板（当前模板 `02fcf2f4` 只支持流式 Markdown）
   - 或使用 `callbackType: "CALLBACK"` + `cardData` 中添加 action 数据
   - 参考：钉钉开放平台文档 → AI Card → 交互式组件

3. **工作流引擎**
   - `WorkflowDefinition` / `WorkflowStep` / `WorkflowEngine`
   - `WorkflowAgent` 实现 `Agent` 接口
   - `SessionState` 扩展 workflow 字段
   - `AgentRouter` 增加 workflow 路由

**Phase 2 的技术风险：** 卡片按钮模板的 `cardData` 数据格式需要对着钉钉 API 文档调试，connector 里没有参考。

### 8. 关键注意事项

1. **卡片按钮回调走 WebSocket**（`TOPIC_CARD`），不是 HTTP。需在 `registerStream()` 订阅。

2. **按钮 key 全局唯一**，格式：`{workflowId}:{stepId}:{optionId}`。

3. **工作流超时**：30 分钟无交互自动清理，用户再发消息重新触发。

4. **Phase 1 优先**：LLM 多轮对话可以立即实现并验证效果，Phase 2 的按钮交互按需推进。

5. **connector 可复用的模式**：`buildSessionContext` 的 session 隔离策略、`QUEUE_BUSY_ACK_PHRASES` 排队提示、`NEW_SESSION_COMMANDS` 新会话命令。
