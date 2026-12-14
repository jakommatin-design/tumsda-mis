ALTER TABLE app_users
    ADD COLUMN email VARCHAR(255) NULL,
    ADD COLUMN avatar_public_id VARCHAR(255) NULL,
    ADD COLUMN avatar_version BIGINT NULL,
    ADD COLUMN avatar_format VARCHAR(12) NULL;

CREATE TABLE password_reset_tokens (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    user_id CHAR(36) NOT NULL,
    token_hash CHAR(64) NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    used_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX ix_prt_user (church_id, user_id, created_at),
    INDEX ix_prt_hash (token_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE communication_logs (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    channel VARCHAR(16) NOT NULL,
    subject VARCHAR(200) NULL,
    body TEXT NOT NULL,
    recipient_count INT NOT NULL DEFAULT 0,
    status VARCHAR(24) NOT NULL,
    sent_by_user_id CHAR(36) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX ix_comms_church_created (church_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
