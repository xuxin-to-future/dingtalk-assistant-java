# 钉钉智能客服 — Demo 落地 Todo

> 对照 [系统架构.md](./系统架构.md) · 当前阶段：**Demo（不实现 Agent 编排，配置模型直连对话）**

## 架构符合性（本次已调整）

| 架构要求 | 调整前 | 调整后 |
| --- | --- | --- |
| Gateway 不做意图/关键词路由 | `AgentRouter` 按 ticket/客服/workflow 分流 | `BindingResolver` 固定 `main-orchestrator` |
| Session 归属 Gateway | 已基本符合 | 入队前写 user；`handoffStatus=manual` 时跳过 AI |
| sessionKey 格式 | 随路由 agentId 变化 | 统一 `agent:main-orchestrator:dingtalk:...` |
| Demo 不跑 Agent 层 | `AgentService` 多 Agent switch | `assistant.agent-layer-enabled=false` → 仅 `ModelChatService` |
| 模型对话 | 单轮 prompt | `LlmStreamAgent` 读取 Session 多轮历史 |

**仍与架构有差距（后续 Todo）：**

- 接入层与消费层仍在**同一 Spring Boot 进程**（架构 K8s 为 `dingtalk-gateway` + `agent-main` 分离部署）
- `LlmStreamAgent` 仍**直连** `DingTalkApiClient` 发 AI Card，未统一经 `ReplyDispatcher`（§3.1 出站回复）
- 会话/幂等：**Redis** + **MySQL** `message_state` / `message_outbox`（Outbox 双路径已实现）
- Gateway/Agent 仍同进程；MQ 已用 **Redis Streams**（可换 RabbitMQ）
- Main / Customer Agent、委派 MQ、Customer Client 均未实现

---

## P0 — Demo 可跑通（当前迭代）

- [x] `BindingResolver` 替代 Gateway 意图路由
- [x] `ModelChatService` + `assistant.demo-mode` 配置
- [x] Gateway `handoffStatus=manual` 跳过入队
- [x] LLM 多轮：Session 历史注入 chat/completions
- [x] `/new` `新会话` 等命令清空会话
- [ ] **联调**：真实钉钉 Stream + DeepSeek/OpenAI API，验证 AI Card 流式回复
- [ ] **联调**：`mvn spring-boot:run -Dspring-boot.run.arguments="--demo"` 离线 CLI 多轮
- [ ] 生产环境凭据管理（当前写在 `application.yml`，按需拆 `application-local.yml` 并加入 .gitignore）

---

## P1 — 接入层对齐 connector（Gateway）

- [ ] Stream：指数退避重连、连接状态指标 `websocket_reconnect_count`
- [x] 入站幂等：Redis SETNX + TTL（`RedisAssistantStore.claimInbound`）
- [x] 回复幂等：Redis SETNX（`claimReply`）
- [x] 热 Session：Redis JSON + TTL
- [x] 回复增强：思考表情贴/撤、`ReplyEnhancementScope`、排队 ACK 短语
- [ ] 入站解析增强：富文本/图音视频/文件文本抽取、引用链（最多 3 层）
- [ ] Policy 配置化：私聊/群白名单、多 `accounts` 多 Bot 隔离
- [ ] Bindings 配置中心：VIP 群 → `main-vip` 等硬绑定（仍不做语义路由）
- [ ] `ReplyDispatcher` 统一出站：文本 / Markdown / AI Card 流式 / 分块 / 空回复兜底
- [ ] 异步 ACK + 排队提示（对齐 connector `QUEUE_BUSY_ACK_PHRASES`）
- [ ] `peerId` 与 `sessionPeerId` 显式分离（绑路由 vs 建 key）

---

## P2 — 平台层（MQ + 调度）

- [ ] 定义稳定 `InboundEvent` 契约（历史摘要、`ticketId`、`handoffStatus` 随事件下发）
- [x] Redis MQ（`redis-list` / `redis-stream` 可选）
- [x] RabbitMQ（`docker-compose.yml` + `RabbitMqInboundEventPublisher/Consumer`）
- [x] Gateway 只 `publish`，MQ 后台消费（去掉 `processAsync` 直连）
- [ ] 消费端独立进程或模块：`agent-main` Deployment
- [ ] 同 `conversationId` MQ 分区保序
- [x] MySQL 连接 + `message_state`、`message_outbox`、`session_meta` 表（`schema-mysql.sql`）
- [x] Outbox 双路径：`InboundOutboxDispatchService` + `OutboxRelayScheduler`
- [ ] `session_meta` / `ticket_binding` / `bindings` 业务读写
- [ ] Outbox FAILED 告警与人工重放工具

---

## P3 — Agent 层（架构 §3.3–3.6）

- [ ] 实现 **Main Agent**：意图判断、简单 FAQ 自答、委派子任务
- [ ] 实现 **Customer Agent** + **Customer Client**（工单/画像/短信记录/转人工）
- [ ] 委派 topic：`delegate.customer` + `correlationId` 回传 Main
- [ ] `assistant.agent-layer-enabled=true` 切换，下线 Demo 单模型路径或保留为降级
- [ ] 转人工：`handoffStatus=manual` 由 Customer Agent 写入，Gateway 已支持跳过

---

## P4 — 可选能力

- [ ] Workflow 交互卡片（`TOPIC_CARD` 已接，工作流在 agent-layer 关闭时默认不走 Gateway 触发）
- [ ] dev-agent / workflow-agent
- [x] 创建钉钉待办（优先 `dws todo task create`，回退 OpenAPI；指令：`创建待办：标题`）
- [ ] dws Skill 扩展（list/update/delete 等待办能力，非主客服链路）
- [ ] K8s 多 `dingtalk-gateway` Pod + 多 Agent HPA（§5）
- [ ] 监控：`duplicate_rate`、`queue_lag`、`reply_failure_rate`、`active_websocket_count`

---

## 运行方式

```bash
# 编译
mvn clean compile

# 钉钉 Stream（凭据见 application.yml）
mvn spring-boot:run

# 离线 Demo（application-demo.yml，无 Redis）
mvn spring-boot:run -Dspring-boot.run.arguments="--demo"
```

**关键配置：** 直接编辑 `src/main/resources/application.yml`（钉钉、LLM、Redis 等）。

启用完整 Agent 编排后：

```yaml
assistant:
  demo-mode: false
  agent-layer-enabled: true
```
