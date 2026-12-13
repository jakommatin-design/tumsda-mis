ALTER TABLE app_users
    ADD UNIQUE KEY uq_users_church_id (church_id, id);

CREATE TABLE contributions (
    sequence_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    id CHAR(36) NOT NULL,
    church_id CHAR(36) NOT NULL,
    donor_name VARCHAR(200),
    fund VARCHAR(100) NOT NULL,
    received_on DATE NOT NULL,
    amount DECIMAL(15,2) NOT NULL,
    currency CHAR(3) NOT NULL,
    method VARCHAR(20) NOT NULL,
    reference VARCHAR(80),
    notes VARCHAR(1000),
    entry_type VARCHAR(16) NOT NULL,
    reversal_of_sequence_id BIGINT,
    reversal_reason VARCHAR(500),
    created_by_user_id CHAR(36) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_contributions_id (id),
    UNIQUE KEY uq_contributions_church_sequence (church_id, sequence_id),
    UNIQUE KEY uq_contributions_reversal (church_id, reversal_of_sequence_id),
    INDEX ix_contributions_church_date (church_id, received_on, sequence_id),
    INDEX ix_contributions_church_fund (church_id, fund, sequence_id),
    CONSTRAINT fk_contributions_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_contributions_creator FOREIGN KEY (church_id, created_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT fk_contributions_reversal FOREIGN KEY (church_id, reversal_of_sequence_id)
        REFERENCES contributions (church_id, sequence_id),
    CONSTRAINT chk_contributions_amount CHECK (amount <> 0),
    CONSTRAINT chk_contributions_currency CHECK (currency REGEXP '^[A-Z]{3}$'),
    CONSTRAINT chk_contributions_method CHECK (method IN ('CASH', 'BANK_TRANSFER', 'MOBILE_MONEY', 'CHEQUE', 'OTHER')),
    CONSTRAINT chk_contributions_entry CHECK (
        (entry_type = 'RECEIPT' AND amount > 0 AND reversal_of_sequence_id IS NULL AND reversal_reason IS NULL)
        OR (entry_type = 'REVERSAL' AND amount < 0 AND reversal_of_sequence_id IS NOT NULL AND reversal_reason IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;