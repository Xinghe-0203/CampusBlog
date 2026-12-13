package com.example.edu_project.utils;

import com.example.edu_project.common.exception.BusinessException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

/** 签名与解析只处理不可变令牌。当前角色、状态、所属设备以数据库为准。 */
@Component
public final class JwtCodec {
    public enum Kind { ACCESS, REFRESH }
    public record Identity(long userId, String tokenId) {}
    public record Pair(String accessId, String refreshId, String access, String refresh, long expiresAt) {
        @Override public String toString() { return "Pair[redacted]"; }
    }

    private final SecretKey key;
    private final JwtParser parser;
    private final long accessTtl;
    private final long refreshTtl;

    public JwtCodec(@Value("${jwt.secret}") String secret,
                    @Value("${jwt.expiration}") long accessTtl,
                    @Value("${jwt.refresh-expiration}") long refreshTtl) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("JWT 密钥至少需要 32 字节");
        }
        if (accessTtl < 1000 || refreshTtl < accessTtl) {
            throw new IllegalStateException("访问有效期至少 1 秒，刷新有效期不能短于访问有效期");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.parser = Jwts.parser().verifyWith(key).build();
        this.accessTtl = accessTtl;
        this.refreshTtl = refreshTtl;
    }

    public Pair issue(long userId) {
        long now = System.currentTimeMillis();
        String accessId = UUID.randomUUID().toString();
        String refreshId = UUID.randomUUID().toString();
        long expires = Math.addExact(now, refreshTtl);
        return new Pair(accessId, refreshId,
                sign(userId, accessId, Kind.ACCESS, now, Math.addExact(now, accessTtl)),
                sign(userId, refreshId, Kind.REFRESH, now, expires),
                (expires / 1000) * 1000);
    }

    private String sign(long userId, String id, Kind kind, long now, long expires) {
        return Jwts.builder().id(id).subject(Long.toString(userId)).claim("type", kind.name())
                .issuedAt(new Date(now)).expiration(new Date(expires)).signWith(key).compact();
    }

    public Identity decode(String token, Kind expected) {
        if (StringUtils.hasText(token)) {
            try {
                Claims claims = parser.parseSignedClaims(token).getPayload();
                if (expected.name().equals(claims.get("type", String.class))
                        && claims.getExpiration() != null && claims.getExpiration().after(new Date())
                        && StringUtils.hasText(claims.getId())) {
                    long userId = Long.parseLong(claims.getSubject());
                    if (userId > 0) return new Identity(userId, claims.getId());
                }
            } catch (JwtException | IllegalArgumentException ignored) {
                // 不回传或记录解析器消息，避免将请求中的凭据写入日志。
            }
        }
        throw new BusinessException(401, "登录凭据无效或已过期，请重新登录");
    }
}
