ALTER TABLE cms_pages
    DROP CHECK chk_cms_pages_status,
    ADD COLUMN page_type VARCHAR(24) NOT NULL DEFAULT 'STANDARD',
    ADD COLUMN navigation_label VARCHAR(80) NULL,
    ADD COLUMN excerpt VARCHAR(500) NULL,
    ADD COLUMN hero_title VARCHAR(200) NULL,
    ADD COLUMN hero_subtitle VARCHAR(500) NULL,
    ADD COLUMN hero_image_url VARCHAR(1000) NULL,
    ADD COLUMN seo_title VARCHAR(200) NULL,
    ADD COLUMN seo_description VARCHAR(320) NULL,
    ADD COLUMN featured BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN sort_order INT NOT NULL DEFAULT 0,
    ADD COLUMN sections JSON NULL,
    ADD COLUMN design JSON NULL,
    ADD COLUMN archived_at TIMESTAMP NULL,
    ADD CONSTRAINT chk_cms_pages_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED')),
    ADD CONSTRAINT chk_cms_pages_type CHECK (page_type IN ('HOME', 'ABOUT', 'MINISTRIES', 'EVENTS', 'GIVING', 'CONTACT', 'NEWS', 'STANDARD'));

CREATE INDEX ix_cms_pages_church_status_updated ON cms_pages (church_id, status, updated_at);