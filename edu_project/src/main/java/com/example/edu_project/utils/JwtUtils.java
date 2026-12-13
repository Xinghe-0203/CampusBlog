package com.example.edu_project.utils;

import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.SysUser;
import com.example.edu_project.mapper.SysUserMapper;
import com.example.edu_project.vo.user.UserLoginResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;

/** 令牌生命周期的事务边界。认证只解析一次 JWT，再以单条查询读取设备和当前权限。 */
@Service
@RequiredArgsConstructor
public class JwtUtils {
    private final JwtCodec codec;
    private final DeviceSessions devices;
    private final SysUserMapper users;

    @Transactional(rollbackFor = Exception.class)
    public UserLoginResponse openSession(SysUser verified) {
        // BCrypt 校验后核对原密码快照和当前状态，不覆盖账号的其他字段。
        if (users.acceptLogin(verified.getId(), verified.getPassword(), LocalDateTime.now()) != 1) {
            throw new BusinessException(401, "账号信息已变更，请重新登录");
        }
        SysUser current = users.selectById(verified.getId());
        JwtCodec.Pair pair = codec.issue(current.getId());
        devices.add(current.getId(), pair);
        return response(current, pair);
    }

    @Transactional(rollbackFor = Exception.class)
    public UserLoginResponse refreshSession(String token) {
        JwtCodec.Identity identity = codec.decode(token, JwtCodec.Kind.REFRESH);
        JwtCodec.Pair pair = codec.issue(identity.userId());
        devices.rotate(identity, pair);
        SysUser current = users.selectById(identity.userId());
        if (current == null || !Integer.valueOf(1).equals(current.getStatus())) {
            throw new BusinessException(401, "账号不可用，请重新登录");
        }
        if (current.getLockUntil() != null && current.getLockUntil().isAfter(LocalDateTime.now())) {
            throw new BusinessException(403, "账号已被锁定");
        }
        return response(current, pair);
    }

    private UserLoginResponse response(SysUser user, JwtCodec.Pair pair) {
        return new UserLoginResponse(user.getId(), user.getUsername(), user.getNickname(), user.getAvatar(),
                user.getEmail(), pair.access(), pair.refresh(), user.getRole());
    }

    public UserContext authenticate(String accessToken) {
        return devices.authenticate(codec.decode(accessToken, JwtCodec.Kind.ACCESS));
    }

    @Transactional(rollbackFor = Exception.class)
    public void logout(String accessToken, boolean keepCurrent) {
        JwtCodec.Identity identity = codec.decode(accessToken, JwtCodec.Kind.ACCESS);
        if (keepCurrent) devices.logoutOthers(identity);
        else devices.logout(identity);
    }

    public int getUserDeviceCount(Long userId) {
        return devices.count(userId);
    }

    public void revokeAllUserTokens(Long userId) {
        devices.revokeAll(userId);
    }

    public void cleanExpiredTokens() {
        devices.cleanExpired();
    }

    public String extractTokenFromRequest(HttpServletRequest request) {
        String value = request.getHeader("Authorization");
        return StringUtils.hasText(value) && value.startsWith("Bearer ") ? value.substring(7) : null;
    }
}
