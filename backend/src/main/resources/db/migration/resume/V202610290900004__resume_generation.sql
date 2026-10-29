-- D: server-frozen generation inputs and bounded task lifecycle, no foreign-module tables.
CREATE TABLE resume_generation (
    task_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    owner_user_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    resume_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    target_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    basis_json LONGTEXT NOT NULL,
    validation_json LONGTEXT NULL,
    status VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    error_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    version_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NULL,
    revision_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NULL,
    export_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NULL,
    worker_token VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY(task_id),
    INDEX idx_resume_generation_document(resume_id,status),
    CONSTRAINT fk_resume_generation_owner FOREIGN KEY(resume_id,owner_user_id)
        REFERENCES resume_document(resume_id,owner_user_id) ON DELETE CASCADE,
    CONSTRAINT chk_resume_generation_status CHECK(status IN
        ('QUEUED','GENERATING','VALIDATING','PDF_PENDING','SUCCEEDED','FAILED','SAVED_PDF_FAILED')),
    CONSTRAINT chk_resume_generation_saved CHECK(
        (version_id IS NULL AND revision_id IS NULL AND validation_json IS NULL AND export_id IS NULL
            AND status IN ('QUEUED','GENERATING','VALIDATING','FAILED')) OR
        (version_id IS NOT NULL AND revision_id IS NOT NULL AND validation_json IS NOT NULL
            AND status IN ('PDF_PENDING','SUCCEEDED','SAVED_PDF_FAILED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
