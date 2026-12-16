CREATE TABLE profile_forum_seen (
    user_id VARCHAR(128) NOT NULL,
    comment_id CHAR(36) NOT NULL,
    PRIMARY KEY(user_id, comment_id),
    CONSTRAINT fk_profile_seen_comment FOREIGN KEY(comment_id) REFERENCES profile_forum_comment(id) ON DELETE CASCADE
) CHARACTER SET utf8mb4;

CREATE TABLE profile_forum_report (
    id CHAR(36) PRIMARY KEY,
    reporter VARCHAR(128) NOT NULL,
    post_id CHAR(36) NOT NULL,
    comment_id CHAR(36),
    target_id CHAR(36) NOT NULL,
    reason VARCHAR(200) NOT NULL,
    created_at BIGINT NOT NULL,
    UNIQUE(reporter, target_id),
    INDEX profile_report_time(created_at, id),
    CONSTRAINT fk_profile_report_topic FOREIGN KEY(post_id) REFERENCES profile_forum_post(id) ON DELETE CASCADE,
    CONSTRAINT fk_profile_report_comment FOREIGN KEY(comment_id) REFERENCES profile_forum_comment(id) ON DELETE CASCADE
) CHARACTER SET utf8mb4;
