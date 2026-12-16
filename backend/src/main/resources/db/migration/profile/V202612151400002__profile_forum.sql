CREATE TABLE profile_forum_post (
    id CHAR(36) PRIMARY KEY,
    author_id VARCHAR(128) NOT NULL,
    author_name VARCHAR(128) NOT NULL,
    category VARCHAR(20) NOT NULL,
    title VARCHAR(100) NOT NULL,
    body TEXT NOT NULL,
    created_at BIGINT NOT NULL,
    INDEX forum_post_time(created_at, id),
    INDEX forum_post_author(author_id)
) CHARACTER SET utf8mb4;

CREATE TABLE profile_forum_comment (
    id CHAR(36) PRIMARY KEY,
    post_id CHAR(36) NOT NULL,
    reply_to CHAR(36),
    author_id VARCHAR(128) NOT NULL,
    author_name VARCHAR(128) NOT NULL,
    body TEXT NOT NULL,
    created_at BIGINT NOT NULL,
    INDEX forum_comment_time(post_id, created_at, id),
    INDEX forum_comment_author(author_id),
    CONSTRAINT fk_profile_forum_post FOREIGN KEY(post_id) REFERENCES profile_forum_post(id) ON DELETE CASCADE
) CHARACTER SET utf8mb4;
