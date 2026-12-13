package com.example.edu_project.service.auth.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.dto.auth.RegisterVerifyRequest;
import com.example.edu_project.dto.auth.UserLoginRequest;
import com.example.edu_project.dto.auth.UserRegisterRequest;
import com.example.edu_project.dto.user.AdminUserQueryRequest;
import com.example.edu_project.dto.user.UserSearchRequest;
import com.example.edu_project.entity.SysUser;
import com.example.edu_project.mapper.SysUserMapper;
import com.example.edu_project.service.auth.SysUserService;
import com.example.edu_project.config.security.SecurityProperties;
import com.example.edu_project.utils.*;
import com.example.edu_project.vo.user.AdminUserVO;
import com.example.edu_project.vo.user.UserLoginResponse;
import com.example.edu_project.vo.user.UserRegisterResponse;
import com.example.edu_project.vo.user.UserVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 用户服务实现类
 */
@Slf4j
@Service
public class SysUserServiceImpl extends ServiceImpl<SysUserMapper, SysUser> implements SysUserService {

    @Autowired
    private SecurityProperties securityProperties;

    @Autowired
    private JwtUtils jwtUtils;

    @Autowired
    private BCryptPasswordEncoder passwordEncoder;

    @Autowired
    private HtmlSanitizer htmlSanitizer;

    /**
     * 校验密码复杂度
     * 规则：至少8位，包含大小写字母、数字或特殊字符中的至少3种
     * @param password 密码
     * @throws BusinessException 如果密码不符合要求
     */
    private void validatePasswordStrength(String password) {
        if (password == null || password.length() < 8) {
            throw new BusinessException(400, "密码长度至少为8位");
        }
        if (password.length() > 50 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException(400, "密码不能超过 50 个字符或 72 个 UTF-8 字节");
        }
        int categories = 0;
        if (password.matches(".*[A-Z].*")) categories++;
        if (password.matches(".*[a-z].*")) categories++;
        if (password.matches(".*\\d.*")) categories++;
        if (password.matches(".*[!@#$%^&*()_+\\-=\\[\\]{};'\':\"\\\\|,.<>\\/?].*")) categories++;
        if (categories < 3) {
            throw new BusinessException(400, "密码必须包含大小写字母、数字或特殊字符中的至少3种");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public UserRegisterResponse register(UserRegisterRequest request) {
        return registerAccount(request.getUsername(), request.getPassword(), request.getNickname(), request.getEmail());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void registerWithVerifiedEmail(RegisterVerifyRequest request) {
        registerAccount(request.getUsername(), request.getPassword(), request.getNickname(), request.getEmail());
    }

    private UserRegisterResponse registerAccount(String username, String password, String nickname, String email) {
        validatePasswordStrength(password);
        if (email != null && email.length() > 100) throw new BusinessException(400, "邮箱不能超过100个字符");
        if (this.count(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username)) > 0) {
            throw new BusinessException(400, "注册失败，请稍后重试");
        }
        if (email != null && !email.isBlank()
                && this.count(new LambdaQueryWrapper<SysUser>().eq(SysUser::getEmail, email)) > 0) {
            throw new BusinessException(400, "该邮箱已被注册，请使用其他邮箱");
        }

        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode(password));
        String safeNickname = nickname == null || nickname.isBlank()
                ? username : htmlSanitizer.sanitizePlainText(nickname.trim());
        if (safeNickname == null || safeNickname.isBlank() || safeNickname.length() > 50) {
            throw new BusinessException(400, "昵称无效");
        }
        user.setNickname(safeNickname);
        user.setEmail(email);
        user.setRole("user");
        user.setStatus(1);
        user.setLoginFailCount(0);
        try {
            this.save(user);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(400, "注册失败，请稍后重试");
        }
        log.info("用户注册成功: userId={}", user.getId());
        return new UserRegisterResponse(user.getId(), user.getUsername());
    }

    @Override
    public UserLoginResponse login(UserLoginRequest request) {
        // 查询与 BCrypt 校验不占用长事务。错误次数独立提交，避免业务异常将其回滚。
        boolean byEmail = request.getUsername() == null || request.getUsername().isBlank();
        String account = byEmail ? request.getEmail() : request.getUsername();
        if (account == null || account.isBlank()) throw new BusinessException(400, "用户名或邮箱不能为空");
        account = account.trim();

        LambdaQueryWrapper<SysUser> lookup = new LambdaQueryWrapper<>();
        if (byEmail || account.contains("@")) lookup.eq(SysUser::getEmail, account);
        else lookup.eq(SysUser::getUsername, account);
        SysUser user = this.getOne(lookup);
        if (user == null) throw badCredentials();
        checkLoginState(user);
        if (request.getPassword() == null || request.getPassword().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72
                || !passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            LocalDateTime now = LocalDateTime.now().withNano(0);
            SecurityProperties.LoginLock policy = securityProperties.getLogin();
            baseMapper.incrementLoginFailCount(user.getId(), user.getPassword(), policy.getMaxFailCount(),
                    now, now.plusMinutes(policy.getLockMinutes()));
            SysUser current = this.getById(user.getId());
            if (current != null) checkLoginState(current);
            throw badCredentials();
        }

        return jwtUtils.openSession(user);
    }

    private BusinessException badCredentials() {
        return new BusinessException(401, "用户名/邮箱或密码错误");
    }

    private void checkLoginState(SysUser user) {
        LocalDateTime now = LocalDateTime.now();
        if (user.getLockUntil() != null && user.getLockUntil().isAfter(now)) {
            long minutesLeft = java.time.Duration.between(now, user.getLockUntil()).toMinutes() + 1;
            throw new BusinessException(403, "登录失败次数过多，请" + minutesLeft + "分钟后再试");
        }
        if (!Integer.valueOf(1).equals(user.getStatus())) {
            throw new BusinessException(403, "账号已被禁用");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public UserVO getUserById(Long id) {
        SysUser user = this.getById(id);
        if (user == null) return null;
        return id.equals(SecurityUtils.getCurrentUserIdOrNull()) || SecurityUtils.isCurrentUserAdmin()
                ? UserConverter.toAccountVO(user) : UserConverter.toUserVO(user);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void changePassword(Long userId, String oldPassword, String newPassword) {
        // 参数校验
        if (userId == null) {
            throw new BusinessException(400, "用户ID不能为空");
        }
        if (oldPassword == null || oldPassword.trim().isEmpty()) {
            throw new BusinessException(400, "旧密码不能为空");
        }
        if (newPassword == null || newPassword.trim().isEmpty()) {
            throw new BusinessException(400, "新密码不能为空");
        }
        if (newPassword.length() < 8) {
            throw new BusinessException(400, "新密码长度至少为8位");
        }

        // 获取用户
        SysUser user = this.getById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }

        // 验证旧密码
        if (oldPassword.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72
                || !passwordEncoder.matches(oldPassword, user.getPassword())) {
            log.warn("用户修改密码失败: userId={}, 原因=旧密码错误", userId);
            throw new BusinessException(400, "旧密码不正确");
        }

        // 新密码复杂度校验
        validatePasswordStrength(newPassword);

        // 更新密码
        replacePassword(user, newPassword);
        log.info("用户修改密码成功: userId={}", userId);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<UserVO> searchUsers(UserSearchRequest request) {
        Page<SysUser> page = new Page<>(request.getPageNum(), request.getPageSize());

        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(SysUser::getStatus, 1);
        // 关键词搜索：支持 username 和 nickname 模糊匹配
        if (request.getKeyword() != null && !request.getKeyword().trim().isEmpty()) {
            String keyword = request.getKeyword().trim();
            wrapper.and(w -> w.like(SysUser::getUsername, keyword)
                    .or()
                    .like(SysUser::getNickname, keyword));
        }

        // 按创建时间倒序
        wrapper.orderByDesc(SysUser::getCreateTime).orderByDesc(SysUser::getId);

        IPage<SysUser> userPage = this.page(page, wrapper);

        // 转换为 UserVO（搜索用户只返回公开信息，隐藏email和role）
        IPage<UserVO> result = new Page<>(userPage.getCurrent(), userPage.getSize(), userPage.getTotal());
        result.setRecords(userPage.getRecords().stream()
                .map(UserConverter::toUserVO)
                .collect(java.util.stream.Collectors.toList()));

        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<AdminUserVO> getAdminUserList(AdminUserQueryRequest request) {
        Page<SysUser> page = new Page<>(request.getPageNum(), request.getPageSize());

        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<>();
        wrapper.ne(SysUser::getIsDeleted, 1);
        // 关键词搜索：支持 username、nickname 和 email 模糊匹配
        if (request.getKeyword() != null && !request.getKeyword().trim().isEmpty()) {
            String keyword = request.getKeyword().trim();
            wrapper.and(w -> w.like(SysUser::getUsername, keyword)
                    .or()
                    .like(SysUser::getNickname, keyword)
                    .or()
                    .like(SysUser::getEmail, keyword));
        }
        // 状态筛选
        if (request.getStatus() != null) {
            wrapper.eq(SysUser::getStatus, request.getStatus());
        }

        // 按创建时间倒序
        wrapper.orderByDesc(SysUser::getCreateTime).orderByDesc(SysUser::getId);

        IPage<SysUser> userPage = this.page(page, wrapper);

        // 转换为 AdminUserVO
        IPage<AdminUserVO> result = new Page<>(userPage.getCurrent(), userPage.getSize(), userPage.getTotal());
        result.setRecords(userPage.getRecords().stream()
                .map(this::convertToAdminUserVO)
                .collect(java.util.stream.Collectors.toList()));

        return result;
    }

    private AdminUserVO convertToAdminUserVO(SysUser user) {
        AdminUserVO vo = new AdminUserVO();
        vo.setId(user.getId());
        vo.setUsername(user.getUsername());
        vo.setNickname(user.getNickname());
        vo.setAvatar(user.getAvatar());
        vo.setEmail(user.getEmail());
        vo.setRole(user.getRole());
        vo.setStatus(user.getStatus());
        vo.setCreateTime(user.getCreateTime());
        vo.setFollowerCount(user.getFollowerCount());
        vo.setFollowingCount(user.getFollowingCount());
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateUserProfile(Long userId, String nickname, String bio) {
        // 参数校验
        if (userId == null) {
            throw new BusinessException(400, "用户ID不能为空");
        }
        if (nickname == null || nickname.trim().isEmpty()) {
            throw new BusinessException(400, "昵称不能为空");
        }
        if (nickname.length() > 50) {
            throw new BusinessException(400, "昵称长度不能超过50字符");
        }
        if (bio != null && bio.length() > 200) {
            throw new BusinessException(400, "个人简介不能超过200字符");
        }

        // 获取用户
        SysUser user = this.getById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }

        String safeNickname = htmlSanitizer.sanitizePlainText(nickname.trim());
        String safeBio = bio == null ? null : htmlSanitizer.sanitizePlainText(bio);
        if (safeNickname == null || safeNickname.isBlank() || safeNickname.length() > 50) {
            throw new BusinessException(400, "昵称无效");
        }
        if (safeBio != null && safeBio.length() > 200) throw new BusinessException(400, "个人简介不能超过200字符");
        updateAccount(fieldsFor(userId)
                .set(SysUser::getNickname, safeNickname)
                .set(bio != null, SysUser::getBio, safeBio));
        log.info("用户资料更新成功: userId={}", userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateAvatar(Long userId, String avatar) {
        if (userId == null) {
            throw new BusinessException(400, "用户ID不能为空");
        }
        if (avatar == null || avatar.trim().isEmpty()) {
            throw new BusinessException(400, "头像URL不能为空");
        }
        if (avatar.length() > 255) {
            throw new BusinessException(400, "头像URL长度不能超过255字符");
        }
        if (!avatar.startsWith("/") && !avatar.startsWith("http://") && !avatar.startsWith("https://")) {
            throw new BusinessException(400, "头像URL格式无效");
        }

        SysUser user = this.getById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }

        updateAccount(fieldsFor(userId).set(SysUser::getAvatar, avatar.trim()));
        log.info("用户头像更新成功: userId={}", userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateCoverImage(Long userId, String coverImage) {
        if (userId == null) {
            throw new BusinessException(400, "用户ID不能为空");
        }
        if (coverImage != null && coverImage.length() > 500) {
            throw new BusinessException(400, "封面图URL长度不能超过500字符");
        }

        SysUser user = this.getById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }

        if (coverImage != null && !coverImage.isBlank()) {
            String trimmed = coverImage.trim();
            if (!trimmed.startsWith("/") && !trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
                throw new BusinessException(400, "封面图URL格式无效");
            }
            user.setCoverImage(trimmed);
        } else {
            user.setCoverImage(null);
        }
        updateAccount(fieldsFor(userId).set(SysUser::getCoverImage, user.getCoverImage()));
        log.info("用户封面图更新成功: userId={}", userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void banUser(Long userId, boolean ban) {
        if (userId == null) {
            throw new BusinessException(400, "用户ID不能为空");
        }

        SysUser user = this.getById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }

        // 不能操作自己
        Long currentUserId = SecurityUtils.getCurrentUserIdOrNull();
        if (currentUserId != null && currentUserId.equals(userId)) {
            throw new BusinessException(400, "不能操作自己的账号");
        }

        // 不能操作其他管理员
        if ("admin".equals(user.getRole())) {
            throw new BusinessException(400, "不能操作管理员账号");
        }

        setAccountStatus(userId, ban ? 0 : 1);
        log.info("用户{}: userId={}", ban ? "已封禁" : "已解封", userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateUserStatus(Long userId, Integer status, Long adminId) {
        if (Objects.equals(userId, adminId)) {
            throw new BusinessException(400, "不能修改自己的账号状态");
        }
        SysUser user = this.getById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }
        if ("admin".equals(user.getRole())) {
            throw new BusinessException(400, "不能修改其他管理员的账号状态");
        }

        int previousStatus = user.getStatus();
        setAccountStatus(userId, status);

        log.info("管理员修改用户状态: adminId={}, targetUserId={}, previousStatus={}, newStatus={}",
                adminId, userId, previousStatus, status);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String resetPassword(Long userId) {
        SysUser user = this.getById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }

        String newPassword = generateRandomPassword(12);
        if ("admin".equals(user.getRole())) throw new BusinessException(403, "不能重置管理员的密码");
        replacePassword(user, newPassword);

        log.info("管理员重置用户密码: adminId={}, targetUserId={}, targetUsername={}",
                SecurityUtils.getCurrentUserId(), userId, user.getUsername());

        return newPassword;
    }

    private String generateRandomPassword(int length) {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!@#$%^&*";
        SecureRandom random = new SecureRandom();
        StringBuilder password = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            password.append(chars.charAt(random.nextInt(chars.length())));
        }
        return password.toString();
    }

    @Override
    @Transactional(readOnly = true)
    public SysUser getUserByEmail(String email) {
        if (email == null || email.trim().isEmpty()) {
            throw new BusinessException(400, "邮箱不能为空");
        }
        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(SysUser::getEmail, email.trim());
        return this.getOne(wrapper);
    }

    @Override
    @Transactional(readOnly = true)
    public UserVO getUserVOByEmail(String email) {
        SysUser user = getUserByEmail(email);
        if (user == null) return null;
        return UserConverter.toUserVO(user);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void resetPassword(String email, String newPassword) {
        // 参数校验
        if (email == null || email.trim().isEmpty()) {
            throw new BusinessException(400, "邮箱不能为空");
        }
        if (newPassword == null || newPassword.trim().isEmpty()) {
            throw new BusinessException(400, "新密码不能为空");
        }

        // 密码复杂度校验
        validatePasswordStrength(newPassword);

        // 查找用户
        SysUser user = getUserByEmail(email);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }

        // 更新密码
        replacePassword(user, newPassword);
        log.info("用户密码重置成功: userId={}, email={}", user.getId(), StringMaskUtils.maskEmail(email));
    }

    private LambdaUpdateWrapper<SysUser> fieldsFor(long userId) {
        return new LambdaUpdateWrapper<SysUser>().eq(SysUser::getId, userId)
                .set(SysUser::getUpdateTime, LocalDateTime.now());
    }

    private void updateAccount(LambdaUpdateWrapper<SysUser> update) {
        if (baseMapper.update(null, update) != 1) {
            throw new BusinessException(409, "账号信息已变更，请重新操作");
        }
    }

    private void replacePassword(SysUser user, String password) {
        updateAccount(fieldsFor(user.getId())
                .eq(SysUser::getPassword, user.getPassword())
                .eq(user.getEmail() != null, SysUser::getEmail, user.getEmail())
                .set(SysUser::getPassword, passwordEncoder.encode(password))
                .set(SysUser::getLoginFailCount, 0)
                .set(SysUser::getLockUntil, null));
        // 与改密同事务删除，回滚不会把有效会话误作已撤销。
        jwtUtils.revokeAllUserTokens(user.getId());
    }

    private void setAccountStatus(long userId, int status) {
        updateAccount(fieldsFor(userId).ne(SysUser::getRole, "admin").set(SysUser::getStatus, status));
        if (status == 0) jwtUtils.revokeAllUserTokens(userId);
    }
}
