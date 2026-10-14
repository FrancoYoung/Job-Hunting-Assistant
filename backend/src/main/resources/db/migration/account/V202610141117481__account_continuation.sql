-- Owner A. Only verified references and durable orchestration metadata; no B/C content is duplicated.
CREATE TABLE account_flow_intent (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    source_kind VARCHAR(8) NOT NULL,
    source_guest_id VARCHAR(36) NULL,
    user_id VARCHAR(36) NULL,
    route_name VARCHAR(40) NOT NULL,
    action_name VARCHAR(40) NOT NULL,
    draft_id VARCHAR(128) NOT NULL,
    draft_revision VARCHAR(128) NOT NULL,
    target_id VARCHAR(128) NOT NULL,
    target_revision VARCHAR(128) NOT NULL,
    target_display_name VARCHAR(160) NOT NULL,
    context_version BIGINT NOT NULL,
    transfer_id VARCHAR(36) NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    CONSTRAINT ck_account_intent_subject CHECK (
        (source_kind = 'USER' AND user_id IS NOT NULL AND source_guest_id IS NULL)
        OR (source_kind = 'GUEST' AND source_guest_id IS NOT NULL)),
    CONSTRAINT ck_account_intent_version CHECK (context_version >= 1)
);
CREATE INDEX ix_account_intent_user ON account_flow_intent (user_id);
CREATE INDEX ix_account_intent_guest ON account_flow_intent (source_guest_id);
CREATE TABLE account_transfer_job (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    source_guest_id VARCHAR(36) NOT NULL,
    target_user_id VARCHAR(36) NOT NULL,
    draft_id VARCHAR(128) NOT NULL,
    draft_revision VARCHAR(128) NOT NULL,
    state VARCHAR(32) NOT NULL,
    inspection_id VARCHAR(128) NULL,
    inspection_state VARCHAR(16) NULL,
    source_revision VARCHAR(128) NULL,
    target_revision VARCHAR(128) NULL,
    inspection_expires_at TIMESTAMP(6) NULL,
    conflict_sections VARCHAR(2048) NULL,
    conflict_count INT NOT NULL DEFAULT 0,
    resolution_token VARCHAR(512) NULL,
    profile_id VARCHAR(128) NULL,
    profile_revision VARCHAR(128) NULL,
    attempts INT NOT NULL DEFAULT 0,
    lease_token VARCHAR(36) NULL,
    lease_until TIMESTAMP(6) NULL,
    error_code VARCHAR(64) NULL,
    CONSTRAINT uq_account_transfer_guest UNIQUE (source_guest_id),
    CONSTRAINT ck_account_transfer_state CHECK (state IN ('PENDING','CHECKING','NEEDS_RESOLUTION','READY','RUNNING','COMPLETED','RETRY_REQUIRED','BLOCKED_DEPENDENCY','CANCELLED'))
);
CREATE INDEX ix_account_transfer_user ON account_transfer_job (target_user_id);
CREATE TABLE account_target_continuation (
    intent_id VARCHAR(36) NOT NULL,
    context_version BIGINT NOT NULL,
    state VARCHAR(32) NOT NULL,
    result_target_id VARCHAR(128) NULL,
    result_revision VARCHAR(128) NULL,
    result_display_name VARCHAR(160) NULL,
    attempts INT NOT NULL DEFAULT 0,
    lease_token VARCHAR(36) NULL,
    lease_until TIMESTAMP(6) NULL,
    error_code VARCHAR(64) NULL,
    PRIMARY KEY (intent_id, context_version),
    CONSTRAINT ck_account_target_state CHECK (state IN ('PENDING','RUNNING','READY','NEEDS_TARGET_SELECTION','RETRY_REQUIRED','BLOCKED_DEPENDENCY','CANCELLED'))
);
