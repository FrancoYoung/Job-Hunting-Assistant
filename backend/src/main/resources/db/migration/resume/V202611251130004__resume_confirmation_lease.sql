CREATE TABLE resume_confirmation_lease (
    resume_id VARCHAR(100) NOT NULL,
    task_id VARCHAR(100) NOT NULL,
    claim_token VARCHAR(36) NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (resume_id, task_id),
    CONSTRAINT fk_resume_confirmation_document FOREIGN KEY (resume_id) REFERENCES resume_document(id) ON DELETE CASCADE
);
