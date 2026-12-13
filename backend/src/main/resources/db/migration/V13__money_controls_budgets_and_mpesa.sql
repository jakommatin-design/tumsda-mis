ALTER TABLE contributions
    ADD COLUMN member_id CHAR(36) NULL,
    ADD COLUMN idempotency_key VARCHAR(80) NULL;

ALTER TABLE contributions
    ADD UNIQUE KEY uq_contributions_church_id (church_id, id),
    ADD UNIQUE KEY uq_contributions_idempotency (church_id, idempotency_key),
    ADD INDEX ix_contributions_church_method_ref (church_id, method, reference),
    ADD INDEX ix_contributions_church_member (church_id, member_id, received_on),
    ADD CONSTRAINT fk_contributions_member FOREIGN KEY (church_id, member_id)
        REFERENCES people (church_id, id);

ALTER TABLE people
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE expenses
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE chart_accounts
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

CREATE TABLE accounting_period_closes (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    label VARCHAR(120) NOT NULL,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    notes VARCHAR(500),
    closed_by_user_id CHAR(36) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reopened_at TIMESTAMP NULL,
    reopened_by_user_id CHAR(36) NULL,
    INDEX ix_period_closes_church_dates (church_id, period_start, period_end),
    CONSTRAINT fk_period_closes_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_period_closes_closer FOREIGN KEY (church_id, closed_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT fk_period_closes_reopener FOREIGN KEY (church_id, reopened_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT chk_period_closes_range CHECK (period_start <= period_end)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE budgets (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    budget_year INT NOT NULL,
    item_type VARCHAR(16) NOT NULL,
    category_or_fund VARCHAR(100) NOT NULL,
    annual_amount DECIMAL(15,2) NOT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'KES',
    notes VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 0,
    created_by_user_id CHAR(36) NOT NULL,
    updated_by_user_id CHAR(36) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uq_budgets_key (church_id, budget_year, item_type, category_or_fund),
    CONSTRAINT fk_budgets_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_budgets_creator FOREIGN KEY (church_id, created_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT fk_budgets_updater FOREIGN KEY (church_id, updated_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT chk_budgets_type CHECK (item_type IN ('INCOME', 'EXPENSE')),
    CONSTRAINT chk_budgets_amount CHECK (annual_amount >= 0),
    CONSTRAINT chk_budgets_currency CHECK (currency REGEXP '^[A-Z]{3}$')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE mpesa_statement_lines (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    import_batch_id CHAR(36) NOT NULL,
    receipt_no VARCHAR(40) NOT NULL,
    received_on DATE NOT NULL,
    completed_at VARCHAR(60),
    details VARCHAR(500),
    payer_name VARCHAR(200),
    payer_phone VARCHAR(50),
    amount DECIMAL(15,2) NOT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'KES',
    match_status VARCHAR(16) NOT NULL DEFAULT 'UNMATCHED',
    matched_contribution_id CHAR(36) NULL,
    imported_by_user_id CHAR(36) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_mpesa_church_receipt (church_id, receipt_no),
    INDEX ix_mpesa_church_status (church_id, match_status, received_on),
    CONSTRAINT fk_mpesa_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_mpesa_importer FOREIGN KEY (church_id, imported_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT fk_mpesa_contribution FOREIGN KEY (church_id, matched_contribution_id)
        REFERENCES contributions (church_id, id),
    CONSTRAINT chk_mpesa_amount CHECK (amount > 0),
    CONSTRAINT chk_mpesa_status CHECK (match_status IN ('UNMATCHED', 'MATCHED', 'IGNORED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
