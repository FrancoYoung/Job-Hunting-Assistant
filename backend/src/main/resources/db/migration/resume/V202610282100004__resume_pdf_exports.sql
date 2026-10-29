-- D: immutable render snapshots and private PDF bytes. No public filesystem paths.
CREATE TABLE resume_export (
    export_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    owner_user_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    resume_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    version_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    revision_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    scope VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    candidate_task_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NULL,
    input_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    snapshot_json LONGTEXT NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    error_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    pdf_bytes MEDIUMBLOB NULL,
    pdf_sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    worker_token VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (export_id),
    INDEX idx_resume_export_input (owner_user_id,resume_id,input_hash,status),
    INDEX idx_resume_export_revision (resume_id,version_id,revision_id,created_at),
    CONSTRAINT fk_resume_export_owner FOREIGN KEY (resume_id,owner_user_id)
        REFERENCES resume_document(resume_id,owner_user_id) ON DELETE CASCADE,
    CONSTRAINT chk_resume_export_scope CHECK (scope IN ('SAVED','CANDIDATE')),
    CONSTRAINT chk_resume_export_status CHECK (status IN ('QUEUED','RUNNING','SUCCEEDED','FAILED','CANCELLED')),
    CONSTRAINT chk_resume_export_result CHECK (
        (status='SUCCEEDED' AND pdf_bytes IS NOT NULL AND pdf_sha256 IS NOT NULL AND error_code IS NULL)
        OR (status<>'SUCCEEDED' AND pdf_bytes IS NULL AND pdf_sha256 IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
