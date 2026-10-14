-- Minimal account-management audit; no credentials, cookies, or student materials are stored here.
CREATE TABLE account_audit_event (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    actor_id VARCHAR(36),
    action VARCHAR(32) NOT NULL,
    target_id VARCHAR(36) NOT NULL,
    result VARCHAR(16) NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL,
    request_id VARCHAR(36) NOT NULL,
    CONSTRAINT ck_account_audit_action CHECK (action IN ('DISABLE_USER', 'ENABLE_USER', 'BOOTSTRAP_ADMIN')),
    CONSTRAINT ck_account_audit_result CHECK (result = 'SUCCESS')
);
CREATE INDEX ix_account_audit_target ON account_audit_event (target_id, occurred_at);

-- Serialize first-administrator initialization across processes; there is no public bootstrap endpoint.
CREATE TABLE account_admin_bootstrap_lock (
    id INT NOT NULL PRIMARY KEY,
    CONSTRAINT ck_account_bootstrap_singleton CHECK (id = 1)
);
INSERT INTO account_admin_bootstrap_lock (id) VALUES (1);
