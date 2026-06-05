# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Build & Run

```bash
# Build
mvn clean compile

# Run with DingTalk Stream (needs real credentials)
mvn spring-boot:run

# Run offline CLI demo (no credentials needed)
mvn spring-boot:run -Dspring-boot.run.arguments="--demo"

# Run tests
mvn test
```

## Project Summary

Spring Boot 2.7.18 / Java 8 / Maven project that implements a DingTalk robot AI assistant. It connects to DingTalk's WebSocket Stream API to receive bot messages (mentions and DMs), and replies via Webhook or AI Card streaming. The LLM path calls any OpenAI-compatible API directly via WebClient SSE streaming; without an API key, a rule-based agent handles weather/time/knowledge/greetings queries.

## Architecture: Data Flow

```
DingTalk WS Stream → DingTalkStreamClient (WebSocket frames)
  → DingTalkGateway (idempotency, policy, routing, session)
    → InMemoryEventQueue (decouples ingest from processing)
      → AgentService (session-locked, async dispatch)
        → Agent impl (DirectReplyAgent or LlmStreamAgent)
          → reply via Webhook text or AI Card streaming
```

## Package Map

| Package | Role |
|---|---|
| `dingtalk/` | External integration — `DingTalkApiClient` (REST: token, webhook, card CRUD, emotion emoji) and `DingTalkStreamClient` (WebSocket: SYSTEM/EVENT/CALLBACK frame handling per dingtalk-stream protocol) |
| `gateway/` | Core pipeline — `DingTalkGateway` is the facade that parses callbacks, checks idempotency, applies policy/ routing/session, and publishes `InboundEvent` to the queue. `AgentRouter` does keyword-based routing (ticket/human/客服 → CUSTOMER_SERVICE, /workflow → WORKFLOW, else DIRECT_REPLY). `ReplyEnhancements` handles thinking emoji, async ACK mode, and group @-prefixing. |
| `agent/` | `Agent` is a `@FunctionalInterface` returning `AgentResult`. `AgentService` selects `DirectReplyAgent` (rule-based) or `LlmStreamAgent` (WebClient-based OpenAI SSE streaming) at startup based on whether `LLM_API_KEY` is set. Session-level `ReentrantLock` ensures per-conversation ordering. |
| `model/` | POJOs (`InboundEvent`, `RawDingTalkCallback`, `RouteDecision`, `AgentResult`, `SessionState`, `StreamEndpoint`) and enums (`AgentType`, `ConversationType`, `MessageStatus`). Java records are NOT used — this codebase targets JDK 8. |
| `store/` | `InMemoryEventQueue` (LinkedBlockingQueue) and `InMemoryStore` (ConcurrentHashMap-backed idempotency sets, session map, message status map). Commented as demo-grade — swap for Kafka/RabbitMQ + Redis in production. |
| `tool/` | Mock implementations for weather (hardcoded city DB), time, and knowledge-base search. Used by `DirectReplyAgent`. |

## Configuration

All config lives in `application.yml` (no required env vars):

- `dingtalk.client-id` / `client-secret` / `account-id` — DingTalk app credentials
- `spring.ai.openai.api-key` / `base-url` / `chat.model` — OpenAI-compatible LLM
- `spring.redis.*` — Redis for idempotency, sessions, processing lock
- `dingtalk.async-mode` / `emotion-enabled` / `queue-busy-ack-enabled` — reply enhancements
- `assistant.demo-mode` / `agent-layer-enabled` — runtime mode

Offline CLI uses profile `demo` → `application-demo.yml`. `LlmProperties.isConfigured()` gates LLM vs rule-based fallback.

## JDK 8 Constraints

This project MUST compile and run on JDK 8. The following Java features are **forbidden**:
- Text blocks (`"""..."""`) — use string concatenation
- Switch expressions with arrows (`case X ->`) — use traditional `case: break;`
- `var` — use explicit types
- Records — use `final class` with constructors and accessor methods
- `Map.of()` / `List.of()` / `Set.of()` — use `new HashMap<>()`, `new ArrayList<>()`, `new HashSet<>(Arrays.asList(...))`
- `String.isBlank()` — use `!s.trim().isEmpty()`
- `Thread.startVirtualThread()` — use `new Thread(...).start()`
- `.toList()` on streams — use `.collect(Collectors.toList())`
- `jakarta.*` annotations — use `javax.*`

## Key Behaviors

- **Idempotency:** `DingTalkGateway` deduplicates inbound messages by `inbound:business:{bot}:{msgId}` key in `InMemoryStore.claimInbound()`. `ReplyDispatcher` deduplicates outbound replies similarly.
- **Group Policy:** `PolicyEngine` drops group messages unless the bot is explicitly @-mentioned (`isInAtList == true`).
- **AI Card Streaming:** `LlmStreamAgent` creates a DingTalk AI Card, then streams LLM output chunks every ~10 tokens via `DingTalkApiClient.streamCard()`, transitioning the card through statuses `2` (inputting) → `3` (finished).
- **Session Model:** Sessions are keyed as `agent:{id}:dingtalk:{account}:{type}:{peerId}` where peerId is the sender for DMs or the conversationId for groups. `SessionState` holds an in-memory message log (role/content pairs).
- **Emotion Emoji:** `ReplyEnhancements.onMessageReceived()` adds a "thinking" emoji on the user's message, and `onMessageComplete()` recalls it — the visual indicator that the bot is working.
