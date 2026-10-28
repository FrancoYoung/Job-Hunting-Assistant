ALTER TABLE profile_pdf_original
    ADD COLUMN owner_kind VARCHAR(8) NOT NULL DEFAULT 'USER',
    DROP PRIMARY KEY,
    ADD PRIMARY KEY (owner_kind, owner_id, import_id),
    ADD CONSTRAINT profile_pdf_owner_kind CHECK (owner_kind IN ('USER', 'GUEST'));
