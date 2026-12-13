ALTER TABLE churches
    ADD COLUMN default_currency CHAR(3) NOT NULL DEFAULT 'KES',
    ADD COLUMN currency_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN profile_completed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN phone VARCHAR(50) NULL,
    ADD COLUMN email VARCHAR(255) NULL,
    ADD COLUMN address VARCHAR(500) NULL,
    ADD CONSTRAINT chk_churches_currency CHECK (default_currency REGEXP '^[A-Z]{3}$');

CREATE TABLE member_import_batches (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    imported_by_user_id CHAR(36) NOT NULL,
    filename VARCHAR(255) NOT NULL,
    imported_count INT NOT NULL DEFAULT 0,
    skipped_count INT NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL DEFAULT 'COMPLETED',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    undone_at TIMESTAMP NULL,
    undone_by_user_id CHAR(36) NULL,
    UNIQUE KEY uq_import_batch_church_id (church_id, id),
    INDEX ix_import_batch_church_created (church_id, created_at),
    CONSTRAINT fk_import_batch_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_import_batch_user FOREIGN KEY (church_id, imported_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT fk_import_batch_undone_user FOREIGN KEY (church_id, undone_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT chk_import_batch_status CHECK (status IN ('COMPLETED', 'UNDONE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE people
    ADD COLUMN import_batch_id CHAR(36) NULL;

ALTER TABLE people
    ADD INDEX ix_people_import_batch (church_id, import_batch_id),
    ADD CONSTRAINT fk_people_import_batch FOREIGN KEY (church_id, import_batch_id)
        REFERENCES member_import_batches (church_id, id);
