-- C-owned initial storage. No foreign-module tables or identifiers are modified.
CREATE TABLE jobs_document (
    kind VARCHAR(24) NOT NULL,
    id VARCHAR(100) NOT NULL,
    owner_id VARCHAR(100) NOT NULL,
    revision BIGINT NOT NULL,
    payload JSON NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (kind, id),
    INDEX idx_jobs_document_owner (kind, owner_id),
    CONSTRAINT chk_jobs_revision CHECK (revision > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
