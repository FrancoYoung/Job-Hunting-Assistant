-- Owner A. Millisecond instants avoid shifting calendar times with the database session time zone.
CREATE TABLE account_job_application (
    id VARCHAR(36) NOT NULL,
    owner_id VARCHAR(36) NOT NULL,
    request_id VARCHAR(36) NOT NULL,
    request_hash CHAR(64),
    company VARCHAR(100),
    position_name VARCHAR(100),
    stage VARCHAR(16),
    next_at_ms BIGINT,
    note VARCHAR(1000),
    row_version BIGINT NOT NULL,
    created_at_ms BIGINT NOT NULL,
    updated_at_ms BIGINT NOT NULL,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (id),
    CONSTRAINT fk_job_application_owner FOREIGN KEY (owner_id) REFERENCES account_user(id),
    CONSTRAINT uq_job_application_request UNIQUE (owner_id, request_id),
    CONSTRAINT ck_job_application_stage CHECK (stage IN ('PLANNED', 'APPLIED', 'INTERVIEW', 'OFFER', 'CLOSED')),
    CONSTRAINT ck_job_application_version CHECK (row_version > 0),
    CONSTRAINT ck_job_application_content CHECK (
        (deleted = FALSE AND request_hash IS NOT NULL AND company IS NOT NULL AND position_name IS NOT NULL
            AND stage IS NOT NULL AND note IS NOT NULL)
        OR (deleted = TRUE AND request_hash IS NULL AND company IS NULL AND position_name IS NULL
            AND stage IS NULL AND next_at_ms IS NULL AND note IS NULL)
    )
);
CREATE INDEX ix_job_application_owner ON account_job_application (owner_id, deleted, updated_at_ms);
