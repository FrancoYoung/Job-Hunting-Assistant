CREATE TABLE profile_pdf_original (
    owner_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    import_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    file_name VARCHAR(200) NOT NULL,
    file_size BIGINT NOT NULL,
    page_count INT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    content LONGBLOB NOT NULL,
    PRIMARY KEY (owner_id, import_id),
    CONSTRAINT profile_pdf_size_limit CHECK (file_size > 0 AND file_size <= 10485760),
    CONSTRAINT profile_pdf_page_limit CHECK (page_count > 0 AND page_count <= 20)
) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
