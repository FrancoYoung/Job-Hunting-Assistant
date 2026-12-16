-- DATETIME snapshots are bound by the application using the UTC JDBC connection.
-- Older queued rows may have been scheduled using the database server's local time.
UPDATE aitools_resume_adoption SET available_at=UTC_TIMESTAMP(6)
WHERE state='PENDING' AND attempts=0 AND available_at>UTC_TIMESTAMP(6);

INSERT INTO aitools_resume_adoption (conversation_id, owner_id, resume_id, task_id, state, available_at)
SELECT d.id, d.owner_id, JSON_UNQUOTE(JSON_EXTRACT(payload, '$.base.resumeId')), d.task_id, 'PENDING', UTC_TIMESTAMP(6)
FROM aitools_document d LEFT JOIN aitools_resume_adoption q ON q.conversation_id = d.id
WHERE q.conversation_id IS NULL
  AND d.kind = 'CONVERSATION' AND d.task_id IS NOT NULL AND expires_at > UTC_TIMESTAMP(6)
  AND JSON_UNQUOTE(JSON_EXTRACT(payload, '$.source')) = 'MODULE_SNAPSHOT'
  AND JSON_UNQUOTE(JSON_EXTRACT(payload, '$.state')) = 'ENDED'
  AND JSON_UNQUOTE(JSON_EXTRACT(payload, '$.result.status')) = 'READY'
  AND JSON_UNQUOTE(JSON_EXTRACT(payload, '$.allowAutonomousChanges')) = 'true'
  AND d.owner_id = CONCAT('USER:', JSON_UNQUOTE(JSON_EXTRACT(payload, '$.accountId')));
