CREATE TABLE aitools_resume_adoption (
    conversation_id VARCHAR(36) NOT NULL,
    owner_id VARCHAR(100) NOT NULL,
    resume_id VARCHAR(100) NOT NULL,
    task_id VARCHAR(36) NOT NULL,
    state VARCHAR(12) NOT NULL,
    available_at DATETIME(6) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    lease_token VARCHAR(36) NULL,
    message VARCHAR(500) NULL,
    PRIMARY KEY (conversation_id),
    INDEX idx_aitools_adoption_due (state, available_at),
    CONSTRAINT fk_aitools_adoption_conversation FOREIGN KEY (conversation_id,owner_id)
        REFERENCES aitools_document (id,owner_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

-- Recover previously generated candidates only where the stored conversation grants automatic adoption.
-- Existing formal receipts make this replay harmless, including historical partial selections.
INSERT INTO aitools_resume_adoption (conversation_id, owner_id, resume_id, task_id, state, available_at)
SELECT id, owner_id, JSON_UNQUOTE(JSON_EXTRACT(payload, '$.base.resumeId')), task_id, 'PENDING', CURRENT_TIMESTAMP(6)
FROM aitools_document
WHERE kind = 'CONVERSATION' AND task_id IS NOT NULL AND expires_at > CURRENT_TIMESTAMP(6)
  AND JSON_UNQUOTE(JSON_EXTRACT(payload, '$.source')) = 'MODULE_SNAPSHOT'
  AND JSON_UNQUOTE(JSON_EXTRACT(payload, '$.state')) = 'ENDED'
  AND JSON_UNQUOTE(JSON_EXTRACT(payload, '$.result.status')) = 'READY'
  AND JSON_UNQUOTE(JSON_EXTRACT(payload, '$.allowAutonomousChanges')) = 'true'
  AND owner_id = CONCAT('USER:', JSON_UNQUOTE(JSON_EXTRACT(payload, '$.accountId')));
