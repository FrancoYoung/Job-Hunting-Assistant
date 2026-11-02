CREATE TABLE resume_document (
    id VARCHAR(100) NOT NULL PRIMARY KEY,
    owner_id VARCHAR(100) NOT NULL,
    revision BIGINT NOT NULL,
    payload LONGTEXT NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    INDEX idx_resume_document_owner (owner_id, updated_at)
);
