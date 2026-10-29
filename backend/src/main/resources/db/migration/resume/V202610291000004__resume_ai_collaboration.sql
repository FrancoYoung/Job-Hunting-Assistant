-- Complete-v1 E handoffs and durable confirmation notifications. D-owned rows only.
CREATE TABLE resume_ai_request (
 task_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 owner_user_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 resume_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 kind VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 context_json LONGTEXT NOT NULL,
 instruction TEXT NULL,
 state VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 changes_json LONGTEXT NOT NULL,
 report_json LONGTEXT NULL,
 error_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
 created_at DATETIME(6) NOT NULL, updated_at DATETIME(6) NOT NULL,
 PRIMARY KEY(task_id), INDEX idx_resume_ai_request_owner(owner_user_id),
 CONSTRAINT fk_resume_ai_request_task FOREIGN KEY(task_id) REFERENCES resume_task(task_id) ON DELETE CASCADE,
 CONSTRAINT fk_resume_ai_request_owner FOREIGN KEY(resume_id,owner_user_id) REFERENCES resume_document(resume_id,owner_user_id) ON DELETE CASCADE,
 CONSTRAINT chk_resume_ai_request_kind CHECK(kind IN ('CANDIDATE','SCORE')),
 CONSTRAINT chk_resume_ai_request_state CHECK(state IN ('PENDING','READY','BLOCKED','FAILED','STALE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE resume_ai_outbox (
 event_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 task_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 owner_user_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 resume_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 receipt_json LONGTEXT NOT NULL,
 state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 attempts INT NOT NULL,
 error_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
 created_at DATETIME(6) NOT NULL, updated_at DATETIME(6) NOT NULL,
 PRIMARY KEY(event_id), UNIQUE KEY uk_resume_ai_outbox_task(task_id), INDEX idx_resume_ai_outbox_pending(state,updated_at),
 CONSTRAINT fk_resume_ai_outbox_owner FOREIGN KEY(resume_id,owner_user_id) REFERENCES resume_document(resume_id,owner_user_id) ON DELETE CASCADE,
 CONSTRAINT chk_resume_ai_outbox_state CHECK(state IN ('PENDING','SENT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
