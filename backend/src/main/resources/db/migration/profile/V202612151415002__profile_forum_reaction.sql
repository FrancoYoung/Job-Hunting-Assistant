CREATE TABLE profile_forum_reaction (
    post_id CHAR(36) NOT NULL,
    user_id VARCHAR(128) NOT NULL,
    kind VARCHAR(12) NOT NULL,
    PRIMARY KEY (post_id, kind, user_id),
    INDEX forum_reaction_user(user_id, kind, post_id),
    CONSTRAINT fk_profile_reaction_post FOREIGN KEY(post_id) REFERENCES profile_forum_post(id) ON DELETE CASCADE
) CHARACTER SET utf8mb4;
