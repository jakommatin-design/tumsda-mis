ALTER TABLE documents
    ADD COLUMN archived_at TIMESTAMP NULL;

ALTER TABLE documents
    ADD INDEX ix_documents_church_archived_created (church_id, archived_at, created_at);