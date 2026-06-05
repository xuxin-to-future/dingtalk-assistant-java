CREATE TABLE IF NOT EXISTS message_state (
    event_id        VARCHAR(128)  NOT NULL PRIMARY KEY,
    bot_client_id   VARCHAR(64)   NOT NULL DEFAULT '',
    msg_id          VARCHAR(128)  NOT NULL DEFAULT '',
    session_key     VARCHAR(191)  NOT NULL DEFAULT '',
    status          VARCHAR(32)   NOT NULL,
    error_message   VARCHAR(512)  NULL,
    created_at      DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY idx_status_updated (status, updated_at),
    KEY idx_session_key (session_key(191))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS message_outbox (
    id              BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    event_id        VARCHAR(128)  NOT NULL,
    payload         MEDIUMTEXT    NOT NULL,
    status          VARCHAR(16)   NOT NULL DEFAULT 'PENDING',
    retry_count     INT           NOT NULL DEFAULT 0,
    last_error      VARCHAR(512)  NULL,
    created_at      DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    sent_at         DATETIME(3)   NULL,
    UNIQUE KEY uk_event_id (event_id),
    KEY idx_pending_created (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS session_meta (
    session_key     VARCHAR(191)  NOT NULL PRIMARY KEY,
    handoff_status  VARCHAR(32)   NOT NULL DEFAULT 'active',
    ticket_id       VARCHAR(64)   NULL,
    conversation_id VARCHAR(128)  NULL,
    account_id      VARCHAR(64)   NULL,
    created_at      DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
