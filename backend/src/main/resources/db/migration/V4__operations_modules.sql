CREATE TABLE chart_accounts (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    account_code VARCHAR(30) NOT NULL,
    name VARCHAR(200) NOT NULL,
    category VARCHAR(20) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by_user_id CHAR(36) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_chart_accounts_church_code (church_id, account_code),
    UNIQUE KEY uq_chart_accounts_church_id (church_id, id),
    CONSTRAINT fk_chart_accounts_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_chart_accounts_creator FOREIGN KEY (church_id, created_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT chk_chart_accounts_category CHECK (category IN ('ASSET', 'LIABILITY', 'EQUITY', 'INCOME', 'EXPENSE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE journal_entries (
    sequence_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    id CHAR(36) NOT NULL,
    church_id CHAR(36) NOT NULL,
    entry_date DATE NOT NULL,
    currency CHAR(3) NOT NULL,
    reference VARCHAR(80),
    description VARCHAR(1000) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    created_by_user_id CHAR(36) NOT NULL,
    posted_by_user_id CHAR(36),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    posted_at TIMESTAMP NULL,
    UNIQUE KEY uq_journal_entries_id (id),
    UNIQUE KEY uq_journal_entries_church_sequence (church_id, sequence_id),
    INDEX ix_journal_entries_church_date (church_id, entry_date, sequence_id),
    CONSTRAINT fk_journal_entries_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_journal_entries_creator FOREIGN KEY (church_id, created_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT fk_journal_entries_poster FOREIGN KEY (church_id, posted_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT chk_journal_entries_status CHECK (status IN ('DRAFT', 'POSTED')),
    CONSTRAINT chk_journal_entries_currency CHECK (currency REGEXP '^[A-Z]{3}$')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE journal_lines (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    journal_sequence_id BIGINT NOT NULL,
    account_id CHAR(36) NOT NULL,
    line_number SMALLINT NOT NULL,
    description VARCHAR(500),
    debit DECIMAL(15,2) NOT NULL DEFAULT 0,
    credit DECIMAL(15,2) NOT NULL DEFAULT 0,
    UNIQUE KEY uq_journal_lines_number (church_id, journal_sequence_id, line_number),
    CONSTRAINT fk_journal_lines_entry FOREIGN KEY (church_id, journal_sequence_id)
        REFERENCES journal_entries (church_id, sequence_id),
    CONSTRAINT fk_journal_lines_account FOREIGN KEY (church_id, account_id)
        REFERENCES chart_accounts (church_id, id),
    CONSTRAINT chk_journal_lines_one_side CHECK (
        (debit > 0 AND credit = 0) OR (credit > 0 AND debit = 0)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE expenses (
    sequence_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    id CHAR(36) NOT NULL,
    church_id CHAR(36) NOT NULL,
    category VARCHAR(100) NOT NULL,
    vendor VARCHAR(200),
    description VARCHAR(1000) NOT NULL,
    incurred_on DATE NOT NULL,
    amount DECIMAL(15,2) NOT NULL,
    currency CHAR(3) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    requested_by_user_id CHAR(36) NOT NULL,
    decided_by_user_id CHAR(36),
    decision_note VARCHAR(500),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uq_expenses_id (id),
    UNIQUE KEY uq_expenses_church_sequence (church_id, sequence_id),
    INDEX ix_expenses_church_date (church_id, incurred_on, sequence_id),
    CONSTRAINT fk_expenses_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_expenses_requester FOREIGN KEY (church_id, requested_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT fk_expenses_decider FOREIGN KEY (church_id, decided_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT chk_expenses_amount CHECK (amount > 0),
    CONSTRAINT chk_expenses_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'PAID')),
    CONSTRAINT chk_expenses_currency CHECK (currency REGEXP '^[A-Z]{3}$')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE attendance_sessions (
    sequence_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    id CHAR(36) NOT NULL,
    church_id CHAR(36) NOT NULL,
    title VARCHAR(200) NOT NULL,
    held_on DATE NOT NULL,
    notes VARCHAR(1000),
    recorded_by_user_id CHAR(36) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_attendance_sessions_id (id),
    UNIQUE KEY uq_attendance_sessions_church_sequence (church_id, sequence_id),
    INDEX ix_attendance_sessions_church_date (church_id, held_on, sequence_id),
    CONSTRAINT fk_attendance_sessions_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_attendance_sessions_recorder FOREIGN KEY (church_id, recorded_by_user_id)
        REFERENCES app_users (church_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE attendance_entries (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    session_sequence_id BIGINT NOT NULL,
    person_id CHAR(36) NOT NULL,
    status VARCHAR(16) NOT NULL,
    recorded_by_user_id CHAR(36) NOT NULL,
    recorded_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_attendance_person_session (church_id, session_sequence_id, person_id),
    CONSTRAINT fk_attendance_entry_session FOREIGN KEY (church_id, session_sequence_id)
        REFERENCES attendance_sessions (church_id, sequence_id),
    CONSTRAINT fk_attendance_entry_person FOREIGN KEY (church_id, person_id)
        REFERENCES people (church_id, id),
    CONSTRAINT fk_attendance_entry_recorder FOREIGN KEY (church_id, recorded_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT chk_attendance_status CHECK (status IN ('PRESENT', 'ABSENT', 'EXCUSED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE church_assets (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    asset_tag VARCHAR(80) NOT NULL,
    name VARCHAR(200) NOT NULL,
    category VARCHAR(100) NOT NULL,
    acquired_on DATE,
    purchase_cost DECIMAL(15,2),
    currency CHAR(3) NOT NULL,
    location VARCHAR(200),
    condition_status VARCHAR(20) NOT NULL DEFAULT 'GOOD',
    active BOOLEAN NOT NULL DEFAULT TRUE,
    notes VARCHAR(1000),
    created_by_user_id CHAR(36) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_church_assets_tag (church_id, asset_tag),
    CONSTRAINT fk_church_assets_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_church_assets_creator FOREIGN KEY (church_id, created_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT chk_church_assets_condition CHECK (condition_status IN ('NEW', 'GOOD', 'NEEDS_REPAIR', 'RETIRED')),
    CONSTRAINT chk_church_assets_cost CHECK (purchase_cost IS NULL OR purchase_cost >= 0),
    CONSTRAINT chk_church_assets_currency CHECK (currency REGEXP '^[A-Z]{3}$')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE ministries (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    name VARCHAR(160) NOT NULL,
    description VARCHAR(1000),
    leader_person_id CHAR(36),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by_user_id CHAR(36) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_ministries_church_name (church_id, name),
    UNIQUE KEY uq_ministries_church_id (church_id, id),
    CONSTRAINT fk_ministries_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_ministries_leader FOREIGN KEY (church_id, leader_person_id)
        REFERENCES people (church_id, id),
    CONSTRAINT fk_ministries_creator FOREIGN KEY (church_id, created_by_user_id)
        REFERENCES app_users (church_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE ministry_members (
    church_id CHAR(36) NOT NULL,
    ministry_id CHAR(36) NOT NULL,
    person_id CHAR(36) NOT NULL,
    role_name VARCHAR(100) NOT NULL DEFAULT 'MEMBER',
    joined_at DATE NOT NULL,
    PRIMARY KEY (church_id, ministry_id, person_id),
    CONSTRAINT fk_ministry_members_ministry FOREIGN KEY (church_id, ministry_id)
        REFERENCES ministries (church_id, id),
    CONSTRAINT fk_ministry_members_person FOREIGN KEY (church_id, person_id)
        REFERENCES people (church_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE cms_pages (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    slug VARCHAR(160) NOT NULL,
    title VARCHAR(200) NOT NULL,
    body MEDIUMTEXT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    created_by_user_id CHAR(36) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    published_at TIMESTAMP NULL,
    UNIQUE KEY uq_cms_pages_church_slug (church_id, slug),
    CONSTRAINT fk_cms_pages_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_cms_pages_creator FOREIGN KEY (church_id, created_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT chk_cms_pages_status CHECK (status IN ('DRAFT', 'PUBLISHED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE documents (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    title VARCHAR(200) NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    storage_key CHAR(36) NOT NULL,
    content_type VARCHAR(120) NOT NULL,
    file_size BIGINT NOT NULL,
    category VARCHAR(100) NOT NULL,
    uploaded_by_user_id CHAR(36) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX ix_documents_church_created (church_id, created_at),
    CONSTRAINT fk_documents_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_documents_uploader FOREIGN KEY (church_id, uploaded_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT chk_documents_size CHECK (file_size > 0 AND file_size <= 10485760)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;