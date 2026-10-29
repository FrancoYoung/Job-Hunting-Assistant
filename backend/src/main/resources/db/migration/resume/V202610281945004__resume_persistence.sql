-- D-owned P2 persistence. No foreign-module table is queried or changed.
-- Opaque identifiers are case-sensitive. Text JSON is preserved without MySQL normalization.
CREATE TABLE resume_document (
    resume_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    owner_user_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title VARCHAR(160) NOT NULL,
    state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    current_version_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NULL,
    current_revision_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (resume_id),
    UNIQUE KEY uk_resume_document_owner (resume_id, owner_user_id),
    INDEX idx_resume_document_owner (owner_user_id, state, updated_at),
    CONSTRAINT chk_resume_document_state CHECK (state IN ('ACTIVE','DELETED')),
    CONSTRAINT chk_resume_document_current CHECK (
        (current_version_id IS NULL AND current_revision_id IS NULL) OR
        (current_version_id IS NOT NULL AND current_revision_id IS NOT NULL)
    ),
    CONSTRAINT chk_resume_document_deleted CHECK (state <> 'DELETED' OR
        (title = '' AND current_version_id IS NULL AND current_revision_id IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE resume_version (
    version_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    resume_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    origin VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    source_version_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NULL,
    head_revision_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (version_id),
    INDEX idx_resume_version_history (resume_id, created_at),
    CONSTRAINT fk_resume_version_document FOREIGN KEY (resume_id) REFERENCES resume_document(resume_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE resume_revision (
    revision_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    version_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    document_json LONGTEXT NULL,
    basis_json LONGTEXT NULL,
    content_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (revision_id),
    INDEX idx_resume_revision_version (version_id, created_at),
    CONSTRAINT fk_resume_revision_version FOREIGN KEY (version_id) REFERENCES resume_version(version_id) ON DELETE CASCADE,
    CONSTRAINT chk_resume_revision_content CHECK (
        (document_json IS NULL AND content_hash IS NULL) OR
        (document_json IS NOT NULL AND content_hash IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE resume_operation (
    owner_user_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    operation_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    kind VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    receipt_json LONGTEXT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (owner_user_id, operation_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE resume_task (
    task_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    owner_user_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    resume_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    kind VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    base_version_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NULL,
    base_revision_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NULL,
    state VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payload_json LONGTEXT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (task_id),
    INDEX idx_resume_task_owner (owner_user_id, state),
    INDEX idx_resume_task_document (resume_id, created_at),
    CONSTRAINT fk_resume_task_owner FOREIGN KEY (resume_id, owner_user_id)
        REFERENCES resume_document(resume_id, owner_user_id) ON DELETE CASCADE,
    CONSTRAINT chk_resume_task_baseline CHECK (
        (base_version_id IS NULL AND base_revision_id IS NULL) OR
        (base_version_id IS NOT NULL AND base_revision_id IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
