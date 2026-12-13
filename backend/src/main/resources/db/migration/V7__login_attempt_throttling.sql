CREATE TABLE auth_login_attempts (
    attempt_key CHAR(64) NOT NULL PRIMARY KEY,
    failure_count INT NOT NULL,
    window_started_at TIMESTAMP NOT NULL,
    blocked_until TIMESTAMP NULL,
    updated_at TIMESTAMP NOT NULL,
    INDEX ix_auth_login_attempts_updated (updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
