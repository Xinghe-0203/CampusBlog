-- 校园圈私人收藏。选择已有 CampusWall 库后执行，可重复运行；不修改已有动态或文章收藏。
CREATE TABLE IF NOT EXISTS blog_circle_bookmark (
    bookmark_id BIGINT NOT NULL AUTO_INCREMENT,
    owner_id BIGINT NOT NULL,
    post_id BIGINT NOT NULL,
    saved_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (bookmark_id),
    UNIQUE KEY uk_circle_bookmark_owner_post (owner_id, post_id),
    KEY idx_circle_bookmark_owner_order (owner_id, bookmark_id),
    FOREIGN KEY (owner_id) REFERENCES sys_user (id) ON DELETE CASCADE,
    FOREIGN KEY (post_id) REFERENCES blog_circle_post (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='校园圈私人收藏';
