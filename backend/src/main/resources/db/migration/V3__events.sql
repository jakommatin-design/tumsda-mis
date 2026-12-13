CREATE TABLE church_events (
    sequence_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    id CHAR(36) NOT NULL,
    church_id CHAR(36) NOT NULL,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(2000),
    category VARCHAR(100),
    starts_at DATETIME(6) NOT NULL,
    ends_at DATETIME(6),
    venue VARCHAR(200),
    status VARCHAR(16) NOT NULL DEFAULT 'SCHEDULED',
    created_by_user_id CHAR(36) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_church_events_id (id),
    UNIQUE KEY uq_church_events_church_sequence (church_id, sequence_id),
    INDEX ix_church_events_church_starts (church_id, starts_at, sequence_id),
    INDEX ix_church_events_church_status (church_id, status, starts_at),
    CONSTRAINT fk_church_events_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_church_events_creator FOREIGN KEY (church_id, created_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT chk_church_events_status CHECK (status IN ('DRAFT', 'SCHEDULED', 'CANCELLED', 'COMPLETED')),
    CONSTRAINT chk_church_events_time CHECK (ends_at IS NULL OR ends_at >= starts_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;