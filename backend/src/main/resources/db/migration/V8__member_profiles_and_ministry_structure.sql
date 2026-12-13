ALTER TABLE people
    ADD COLUMN baptism_status VARCHAR(20) NOT NULL DEFAULT 'UNCONFIRMED',
    ADD COLUMN baptism_date DATE NULL,
    ADD COLUMN profile_photo_public_id VARCHAR(255) NULL,
    ADD COLUMN profile_photo_version BIGINT NULL,
    ADD COLUMN profile_photo_format VARCHAR(12) NULL;

ALTER TABLE people
    ADD CONSTRAINT chk_people_baptism_status CHECK (baptism_status IN ('BAPTIZED', 'NOT_BAPTIZED', 'UNCONFIRMED')),
    ADD CONSTRAINT chk_people_baptism_date CHECK (
        (baptism_status = 'BAPTIZED' AND baptism_date IS NOT NULL)
        OR (baptism_status <> 'BAPTIZED' AND baptism_date IS NULL)
    );

ALTER TABLE ministries
    ADD COLUMN ministry_type VARCHAR(16) NOT NULL DEFAULT 'MINISTRY',
    ADD COLUMN parent_ministry_id CHAR(36) NULL;

ALTER TABLE ministries
    ADD CONSTRAINT fk_ministries_parent FOREIGN KEY (church_id, parent_ministry_id)
        REFERENCES ministries (church_id, id),
    ADD CONSTRAINT chk_ministries_type CHECK (ministry_type IN ('MINISTRY', 'DEPARTMENT')),
    ADD CONSTRAINT chk_ministries_parent CHECK (
        (ministry_type = 'MINISTRY' AND parent_ministry_id IS NULL)
        OR ministry_type = 'DEPARTMENT'
    );

ALTER TABLE documents
    ADD COLUMN member_id CHAR(36) NULL,
    ADD COLUMN ministry_id CHAR(36) NULL;

ALTER TABLE documents
    ADD INDEX ix_documents_member (church_id, member_id, created_at),
    ADD INDEX ix_documents_ministry (church_id, ministry_id, created_at),
    ADD CONSTRAINT fk_documents_member FOREIGN KEY (church_id, member_id)
        REFERENCES people (church_id, id),
    ADD CONSTRAINT fk_documents_ministry FOREIGN KEY (church_id, ministry_id)
        REFERENCES ministries (church_id, id),
    ADD CONSTRAINT chk_documents_single_owner CHECK (member_id IS NULL OR ministry_id IS NULL);