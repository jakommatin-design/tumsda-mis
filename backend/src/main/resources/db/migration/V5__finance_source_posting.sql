ALTER TABLE journal_entries
    ADD COLUMN source_entity_type VARCHAR(30),
    ADD COLUMN source_entity_id CHAR(36);

ALTER TABLE journal_entries
    ADD UNIQUE KEY uq_journal_entries_source (church_id, source_entity_type, source_entity_id);

ALTER TABLE expenses
    ADD COLUMN payment_method VARCHAR(20),
    ADD COLUMN paid_on DATE;

CREATE TABLE finance_source_mappings (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    mapping_type VARCHAR(32) NOT NULL,
    source_key VARCHAR(100) NOT NULL,
    account_id CHAR(36) NOT NULL,
    created_by_user_id CHAR(36) NOT NULL,
    updated_by_user_id CHAR(36) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uq_finance_source_mapping (church_id, mapping_type, source_key),
    CONSTRAINT fk_finance_source_mapping_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_finance_source_mapping_account FOREIGN KEY (church_id, account_id)
        REFERENCES chart_accounts (church_id, id),
    CONSTRAINT fk_finance_source_mapping_creator FOREIGN KEY (church_id, created_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT fk_finance_source_mapping_updater FOREIGN KEY (church_id, updated_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT chk_finance_source_mapping_type CHECK (
        mapping_type IN ('FUND_CREDIT', 'PAYMENT_METHOD_ASSET', 'EXPENSE_CATEGORY_DEBIT')
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;