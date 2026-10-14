-- Owner A. UTC migration version. Bearer cookies remain client-side; only their SHA-256 hashes are persisted.
CREATE TABLE account_guest (
    id VARCHAR(36) NOT NULL,
    token_hash CHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    bound_user_id VARCHAR(36) NULL,
    row_version BIGINT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_account_guest_token_hash UNIQUE (token_hash),
    CONSTRAINT ck_account_guest_status CHECK (status IN ('ACTIVE', 'BOUND', 'REVOKED')),
    CONSTRAINT ck_account_guest_version CHECK (row_version >= 1),
    CONSTRAINT ck_account_guest_active_unbound CHECK (status <> 'ACTIVE' OR bound_user_id IS NULL),
    CONSTRAINT ck_account_guest_bound_user CHECK (status <> 'BOUND' OR bound_user_id IS NOT NULL)
);
CREATE INDEX ix_account_guest_expiry ON account_guest (expires_at);
