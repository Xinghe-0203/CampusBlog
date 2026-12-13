package com.example.edu_project.utils;

import com.example.edu_project.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 每台设备一行，只保存签名令牌的随机标识，不保存令牌或密码。
 * 所有时间使用 UTC epoch 毫秒。刷新以条件 UPDATE 认领，登出直接删除同一行。
 */
@Repository
@RequiredArgsConstructor
public class DeviceSessions {
    private static final int MAX_DEVICES = 10;
    private static final int CLEANUP_SIZE = 256;
    private final JdbcTemplate db;

    /** 调用方在同一事务内已取得账号写锁；保留最近登录的九个设备，刷新不占新名额。 */
    public void add(long userId, JwtCodec.Pair pair) {
        db.update("DELETE FROM sys_user_session WHERE user_id = ? AND expires_at <= ?",
                userId, System.currentTimeMillis());
        List<Long> previous = db.queryForList(
                "SELECT id FROM sys_user_session WHERE user_id = ? ORDER BY id DESC", Long.class, userId);
        for (int i = MAX_DEVICES - 1; i < previous.size(); i++) {
            db.update("DELETE FROM sys_user_session WHERE user_id = ? AND id = ?", userId, previous.get(i));
        }
        db.update("INSERT INTO sys_user_session (user_id, access_id, refresh_id, expires_at) VALUES (?, ?, ?, ?)",
                userId, pair.accessId(), pair.refreshId(), pair.expiresAt());
    }

    public void rotate(JwtCodec.Identity identity, JwtCodec.Pair pair) {
        int updated = db.update("""
                UPDATE sys_user_session SET access_id = ?, refresh_id = ?, expires_at = ?
                WHERE user_id = ? AND refresh_id = ? AND expires_at > ?
                """, pair.accessId(), pair.refreshId(), pair.expiresAt(),
                identity.userId(), identity.tokenId(), System.currentTimeMillis());
        if (updated != 1) throw invalidSession();
    }

    public UserContext authenticate(JwtCodec.Identity identity) {
        List<UserContext> users = db.query("""
                SELECT u.id, u.role FROM sys_user_session s JOIN sys_user u ON u.id = s.user_id
                WHERE s.user_id = ? AND s.access_id = ? AND s.expires_at > ?
                  AND u.status = 1 AND u.is_deleted = 0
                """, (rs, n) -> new UserContext(rs.getLong(1), rs.getString(2)),
                identity.userId(), identity.tokenId(), System.currentTimeMillis());
        if (users.size() != 1 || users.getFirst().getRole() == null) throw invalidSession();
        return users.getFirst();
    }

    public void logout(JwtCodec.Identity identity) {
        db.update("DELETE FROM sys_user_session WHERE user_id = ? AND access_id = ?",
                identity.userId(), identity.tokenId());
    }

    public void logoutOthers(JwtCodec.Identity identity) {
        // 与登录使用相同的锁顺序；过滤器之后已被轮换的请求不能误删新会话。
        db.update("UPDATE sys_user SET status = status WHERE id = ? AND is_deleted = 0", identity.userId());
        int matched = db.update("""
                UPDATE sys_user_session SET expires_at = expires_at
                WHERE user_id = ? AND access_id = ? AND expires_at > ?
                """, identity.userId(), identity.tokenId(), System.currentTimeMillis());
        if (matched != 1) throw invalidSession();
        db.update("DELETE FROM sys_user_session WHERE user_id = ? AND access_id <> ?",
                identity.userId(), identity.tokenId());
    }

    public void revokeAll(long userId) {
        db.update("DELETE FROM sys_user_session WHERE user_id = ?", userId);
    }

    public int count(long userId) {
        Integer result = db.queryForObject(
                "SELECT COUNT(*) FROM sys_user_session WHERE user_id = ? AND expires_at > ?",
                Integer.class, userId, System.currentTimeMillis());
        return result == null ? 0 : result;
    }

    public void cleanExpired() {
        long now = System.currentTimeMillis();
        List<Long> expired = db.queryForList(
                "SELECT id FROM sys_user_session WHERE expires_at <= ? ORDER BY expires_at LIMIT ?",
                Long.class, now, CLEANUP_SIZE);
        if (!expired.isEmpty()) {
            db.batchUpdate("DELETE FROM sys_user_session WHERE id = ? AND expires_at <= ?", expired,
                    CLEANUP_SIZE, (ps, id) -> { ps.setLong(1, id); ps.setLong(2, now); });
        }
    }

    private BusinessException invalidSession() {
        return new BusinessException(401, "会话已过期或已注销，请重新登录");
    }
}
