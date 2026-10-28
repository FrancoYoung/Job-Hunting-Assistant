-- E owns all payloads and rows here. No access to other modules' tables.
-- LONGTEXT preserves exact JSON round trips on both MySQL and the H2 contract tests.
CREATE TABLE aitools_document (
    id VARCHAR(36) NOT NULL,
    kind VARCHAR(20) NOT NULL,
    owner_id VARCHAR(100) NOT NULL,
    parent_id VARCHAR(36) NULL,
    task_id VARCHAR(36) NULL,
    request_id VARCHAR(100) NULL,
    revision BIGINT NOT NULL,
    payload LONGTEXT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_aitools_owner_id (id, owner_id),
    UNIQUE KEY uk_aitools_request (owner_id, parent_id, request_id),
    UNIQUE KEY uk_aitools_task (owner_id, task_id),
    INDEX idx_aitools_history (owner_id, kind, created_at),
    INDEX idx_aitools_expiry (owner_id, expires_at),
    CONSTRAINT fk_aitools_score_parent FOREIGN KEY (parent_id, owner_id)
        REFERENCES aitools_document (id, owner_id) ON DELETE CASCADE,
    CONSTRAINT chk_aitools_revision CHECK (revision > 0),
    CONSTRAINT chk_aitools_kind CHECK (
        (kind = 'CONVERSATION' AND parent_id IS NULL AND request_id IS NULL) OR
        (kind = 'SCORE' AND parent_id IS NOT NULL AND request_id IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
