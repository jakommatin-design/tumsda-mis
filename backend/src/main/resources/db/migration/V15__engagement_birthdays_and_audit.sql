ALTER TABLE people
    ADD COLUMN birth_date DATE NULL;

ALTER TABLE audit_logs
    ADD COLUMN reason VARCHAR(500) NULL;
