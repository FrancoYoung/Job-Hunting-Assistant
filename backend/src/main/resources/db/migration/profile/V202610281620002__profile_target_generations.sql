CREATE TABLE profile_target_epoch (
    owner_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY,
    generation BIGINT NOT NULL
) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

INSERT INTO profile_target_epoch (owner_id, generation)
SELECT owner_id, revision FROM profile_document;

ALTER TABLE profile_continuation_inspection
    ADD COLUMN target_generation BIGINT NOT NULL DEFAULT 0;
