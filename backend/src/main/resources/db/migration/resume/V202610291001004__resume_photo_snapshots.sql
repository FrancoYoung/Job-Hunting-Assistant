-- D freezes only explicitly selected normalized photo bytes for immutable revision history.
CREATE TABLE resume_photo_snapshot (
    resume_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    owner_user_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    asset_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    width_px INT NOT NULL,
    height_px INT NOT NULL,
    png_bytes MEDIUMBLOB NOT NULL,
    PRIMARY KEY(resume_id,asset_id,sha256),
    CONSTRAINT fk_resume_photo_owner FOREIGN KEY(resume_id,owner_user_id)
        REFERENCES resume_document(resume_id,owner_user_id) ON DELETE CASCADE,
    CONSTRAINT chk_resume_photo_size CHECK(width_px BETWEEN 32 AND 2048 AND height_px BETWEEN 32 AND 2048 AND OCTET_LENGTH(png_bytes)<=2097152)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
