CREATE TABLE profile_comment_reaction (
    comment_id CHAR(36) NOT NULL,
    user_id VARCHAR(128) NOT NULL,
    kind VARCHAR(12) NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (comment_id, kind, user_id),
    INDEX profile_saved_comments(user_id, kind, created_at, comment_id),
    CONSTRAINT fk_profile_comment_reaction FOREIGN KEY(comment_id) REFERENCES profile_forum_comment(id) ON DELETE CASCADE
) CHARACTER SET utf8mb4;
