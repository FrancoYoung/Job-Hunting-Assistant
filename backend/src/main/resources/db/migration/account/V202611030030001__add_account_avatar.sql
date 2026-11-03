-- Owner A. Sanitized 256x256 PNG, private to the account; NULL uses the username initial.
ALTER TABLE account_user ADD COLUMN avatar_png MEDIUMBLOB NULL;
