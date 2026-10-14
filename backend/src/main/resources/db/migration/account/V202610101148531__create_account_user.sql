-- Owner A. UTC timestamps are supplied by the application; passwords are algorithm-tagged hashes.
CREATE TABLE account_user (
    id VARCHAR(36) NOT NULL,
    username VARCHAR(32) NOT NULL,
    username_normalized VARCHAR(32) NOT NULL,
    password_hash VARCHAR(512) NOT NULL,
    role VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    auth_version BIGINT NOT NULL,
    row_version BIGINT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uq_account_username UNIQUE (username_normalized),
    CONSTRAINT ck_account_role CHECK (role IN ('STUDENT', 'ADMIN')),
    CONSTRAINT ck_account_status CHECK (status IN ('ACTIVE', 'DISABLED', 'DELETING', 'DELETED')),
    CONSTRAINT ck_account_auth_version CHECK (auth_version >= 1),
    CONSTRAINT ck_account_row_version CHECK (row_version >= 1)
);
