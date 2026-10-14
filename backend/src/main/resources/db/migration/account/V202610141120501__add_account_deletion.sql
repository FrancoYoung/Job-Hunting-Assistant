-- Append-only migration. Only a DELETED tombstone may have its identity fields removed.
ALTER TABLE account_user MODIFY COLUMN username VARCHAR(32) NULL;
ALTER TABLE account_user MODIFY COLUMN username_normalized VARCHAR(32) NULL;
ALTER TABLE account_user MODIFY COLUMN password_hash VARCHAR(512) NULL;
ALTER TABLE account_user ADD CONSTRAINT ck_account_live_identity CHECK (
    status = 'DELETED' OR (username IS NOT NULL AND username_normalized IS NOT NULL AND password_hash IS NOT NULL)
);

CREATE TABLE account_deletion_job (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    target_user_id VARCHAR(36) NOT NULL,
    requested_by VARCHAR(36) NOT NULL,
    state VARCHAR(32) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    completed_at TIMESTAMP(6) NULL,
    claim_token VARCHAR(36) NULL,
    lease_until TIMESTAMP(6) NULL,
    row_version BIGINT NOT NULL,
    automatic_attempts INT NOT NULL,
    error_code VARCHAR(64) NULL,
    retry_allowed BOOLEAN NOT NULL,
    next_retry_at TIMESTAMP(6) NULL,
    CONSTRAINT uq_account_deletion_target UNIQUE (target_user_id),
    CONSTRAINT ck_account_deletion_job_version CHECK (row_version >= 1)
);
CREATE TABLE account_deletion_step (
    job_id VARCHAR(36) NOT NULL,
    module VARCHAR(16) NOT NULL,
    phase VARCHAR(16) NOT NULL,
    state VARCHAR(32) NOT NULL,
    attempt_count INT NOT NULL,
    automatic_attempts INT NOT NULL,
    claim_token VARCHAR(36) NULL,
    lease_until TIMESTAMP(6) NULL,
    row_version BIGINT NOT NULL,
    error_code VARCHAR(64) NULL,
    retry_allowed BOOLEAN NOT NULL,
    next_retry_at TIMESTAMP(6) NULL,
    PRIMARY KEY (job_id, module, phase),
    CONSTRAINT fk_account_deletion_step_job FOREIGN KEY (job_id) REFERENCES account_deletion_job(id),
    CONSTRAINT ck_account_deletion_module CHECK (module IN ('profile','jobs','resume','aitools')),
    CONSTRAINT ck_account_deletion_phase CHECK (phase IN ('PREPARE','CLEANUP')),
    CONSTRAINT ck_account_deletion_step_version CHECK (row_version >= 1)
);
CREATE TABLE account_deletion_audit (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    actor_id VARCHAR(36) NULL,
    job_id VARCHAR(36) NOT NULL,
    target_user_id VARCHAR(36) NOT NULL,
    action VARCHAR(16) NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL,
    CONSTRAINT ck_account_deletion_audit_action CHECK (action IN ('SUBMITTED','COMPLETED'))
);
CREATE INDEX ix_account_deletion_job_work ON account_deletion_job(state, created_at);
