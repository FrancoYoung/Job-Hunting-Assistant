CREATE TABLE profile_guest_draft (
    guest_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY,
    draft_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin UNIQUE,
    revision BIGINT NOT NULL DEFAULT 0,
    payload LONGTEXT,
    expires_at TIMESTAMP(6) NULL,
    bound_user_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
    fenced BOOLEAN NOT NULL DEFAULT FALSE,
    INDEX profile_guest_bound_user (bound_user_id)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE TABLE profile_guest_draft_history (
    guest_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    draft_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    revision BIGINT NOT NULL,
    payload LONGTEXT NOT NULL,
    PRIMARY KEY (guest_id, revision)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE TABLE profile_login_receipt (
    receipt_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    guest_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    draft_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    source_revision BIGINT NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    claimed_user_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
    transfer_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
    INDEX profile_receipt_guest (guest_id)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE TABLE profile_continuation_transfer (
    transfer_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY,
    guest_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL UNIQUE,
    draft_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    source_revision BIGINT NOT NULL,
    target_user_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    origin VARCHAR(16) NOT NULL,
    inspection_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
    completed BOOLEAN NOT NULL DEFAULT FALSE,
    result_payload LONGTEXT,
    INDEX profile_transfer_user (target_user_id)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE TABLE profile_continuation_inspection (
    inspection_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY,
    transfer_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    source_revision BIGINT NOT NULL,
    target_profile_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
    target_revision BIGINT NOT NULL,
    inspection_state VARCHAR(16) NOT NULL,
    affected_sections VARCHAR(512),
    item_count INT NOT NULL DEFAULT 0,
    expires_at TIMESTAMP(6) NOT NULL,
    resolution_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    strategy VARCHAR(16),
    INDEX profile_inspection_transfer (transfer_id)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
