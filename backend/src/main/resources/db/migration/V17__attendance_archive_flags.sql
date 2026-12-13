ALTER TABLE attendance_sessions
    ADD COLUMN archived_at TIMESTAMP NULL;

ALTER TABLE attendance_entries
    ADD COLUMN archived_at TIMESTAMP NULL;
