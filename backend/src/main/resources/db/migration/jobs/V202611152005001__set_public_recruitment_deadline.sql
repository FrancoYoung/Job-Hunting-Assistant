-- C-owned data policy: current public recruitment records use the reviewed deadline.
UPDATE jobs_document
SET payload = JSON_SET(payload, '$.validUntil', '2027-02-10T23:59:59Z'),
    revision = revision + 1,
    updated_at = UTC_TIMESTAMP(6)
WHERE kind = 'RECRUITMENT'
  AND owner_id = 'PUBLIC'
  AND JSON_UNQUOTE(JSON_EXTRACT(payload, '$.status')) = 'ACTIVE';
