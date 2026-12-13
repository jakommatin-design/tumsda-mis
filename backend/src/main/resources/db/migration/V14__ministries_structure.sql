ALTER TABLE people
    ADD COLUMN graduation_date DATE NULL;

ALTER TABLE app_users
    ADD COLUMN person_id CHAR(36) NULL,
    ADD COLUMN ministry_scope_only BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE app_users
    ADD CONSTRAINT fk_users_person FOREIGN KEY (church_id, person_id)
        REFERENCES people (church_id, id);

CREATE TABLE org_units (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    name VARCHAR(160) NOT NULL,
    unit_type VARCHAR(20) NOT NULL DEFAULT 'MINISTRY',
    parent_id CHAR(36) NULL,
    description VARCHAR(1000),
    color_token VARCHAR(24) NOT NULL DEFAULT 'coral',
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by_user_id CHAR(36) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_org_units_church_id (church_id, id),
    UNIQUE KEY uq_org_units_church_name (church_id, name),
    INDEX ix_org_units_parent (church_id, parent_id),
    CONSTRAINT fk_org_units_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_org_units_parent FOREIGN KEY (church_id, parent_id)
        REFERENCES org_units (church_id, id),
    CONSTRAINT fk_org_units_creator FOREIGN KEY (church_id, created_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT chk_org_units_type CHECK (unit_type IN ('CHURCH', 'BOARD', 'DEPARTMENT', 'MINISTRY', 'TEAM')),
    CONSTRAINT chk_org_units_color CHECK (color_token IN ('coral', 'violet', 'teal', 'amber'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT IGNORE INTO org_units (id, church_id, name, unit_type, parent_id, description, active, created_by_user_id, created_at)
SELECT id, church_id, name, ministry_type, parent_ministry_id, description, active, created_by_user_id, created_at
FROM ministries;

CREATE TABLE org_positions (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    org_unit_id CHAR(36) NOT NULL,
    title VARCHAR(120) NOT NULL,
    is_leader BOOLEAN NOT NULL DEFAULT FALSE,
    nominating_required BOOLEAN NOT NULL DEFAULT TRUE,
    term_months INT NOT NULL DEFAULT 12,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_org_positions_church_id (church_id, id),
    INDEX ix_org_positions_unit (church_id, org_unit_id),
    CONSTRAINT fk_org_positions_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_org_positions_unit FOREIGN KEY (church_id, org_unit_id)
        REFERENCES org_units (church_id, id),
    CONSTRAINT chk_org_positions_term CHECK (term_months BETWEEN 1 AND 120)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE org_assignments (
    id CHAR(36) NOT NULL PRIMARY KEY,
    church_id CHAR(36) NOT NULL,
    position_id CHAR(36) NOT NULL,
    person_id CHAR(36) NOT NULL,
    term_start DATE NOT NULL,
    term_end DATE NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    handover_notes VARCHAR(1000),
    handed_over_at TIMESTAMP NULL,
    created_by_user_id CHAR(36) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX ix_org_assignments_position (church_id, position_id, status),
    INDEX ix_org_assignments_person (church_id, person_id, status),
    CONSTRAINT fk_org_assignments_church FOREIGN KEY (church_id) REFERENCES churches (id),
    CONSTRAINT fk_org_assignments_position FOREIGN KEY (church_id, position_id)
        REFERENCES org_positions (church_id, id),
    CONSTRAINT fk_org_assignments_person FOREIGN KEY (church_id, person_id)
        REFERENCES people (church_id, id),
    CONSTRAINT fk_org_assignments_creator FOREIGN KEY (church_id, created_by_user_id)
        REFERENCES app_users (church_id, id),
    CONSTRAINT chk_org_assignments_status CHECK (status IN ('NOMINATED', 'ACTIVE', 'HANDED_OVER', 'ENDED')),
    CONSTRAINT chk_org_assignments_dates CHECK (term_end IS NULL OR term_end >= term_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO org_positions (id, church_id, org_unit_id, title, is_leader, nominating_required, term_months, active)
SELECT UUID(), m.church_id, m.id, 'Leader', TRUE, TRUE, 12, m.active
FROM ministries m
WHERE m.leader_person_id IS NOT NULL;

INSERT INTO org_assignments (id, church_id, position_id, person_id, term_start, status, created_by_user_id)
SELECT UUID(), m.church_id, p.id, m.leader_person_id, DATE(m.created_at), 'ACTIVE', m.created_by_user_id
FROM ministries m
JOIN org_positions p ON p.church_id = m.church_id AND p.org_unit_id = m.id AND p.title = 'Leader'
WHERE m.leader_person_id IS NOT NULL;

ALTER TABLE church_events
    ADD COLUMN ministry_id CHAR(36) NULL;

ALTER TABLE church_events
    ADD INDEX ix_church_events_ministry (church_id, ministry_id);

ALTER TABLE attendance_sessions
    ADD COLUMN ministry_id CHAR(36) NULL;

ALTER TABLE attendance_sessions
    ADD INDEX ix_attendance_ministry (church_id, ministry_id);

ALTER TABLE expenses
    ADD COLUMN ministry_id CHAR(36) NULL;

ALTER TABLE expenses
    ADD INDEX ix_expenses_ministry (church_id, ministry_id);

ALTER TABLE contributions
    ADD COLUMN ministry_id CHAR(36) NULL;

ALTER TABLE contributions
    ADD INDEX ix_contributions_ministry (church_id, ministry_id);
