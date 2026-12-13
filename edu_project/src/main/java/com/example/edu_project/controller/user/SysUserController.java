package com.example.edu_project.controller.user;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.edu_project.annotation.RequiresAuth;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.common.result.Result;
import com.example.edu_project.dto.auth.ChangePasswordRequest;
import com.example.edu_project.dto.auth.UserLoginRequest;
import com.example.edu_project.dto.user.UserProfileRequest;
import com.example.edu_project.dto.user.UserSearchRequest;
import com.example.edu_project.service.auth.SysUserService;
import com.example.edu_project.utils.JwtUtils;
import com.example.edu_project.utils.SecurityUtils;
import com.example.edu_project.vo.user.UserLoginResponse;
import com.example.edu_project.vo.user.UserVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.net.URL;
import java.util.Arrays;
import java.util.List;

/**
 * 用户管理控制器
 */
@Tag(name = "用户管理", description = "用户相关接口")
@RestController
@RequestMapping("/user")
@Validated
@Slf4j
@RequiredArgsConstructor
public class SysUserController {

    private final SysUserService sysUserService;

    private final JwtUtils jwtUtils;

    /**
     * 用户注册（已关闭）
     */
    @Operation(summary = "用户注册", description = "注册功能已关闭，请使用邮箱验证注册")
    @PostMapping("/register")
    public Result<Void> register() {
        throw new BusinessException(403, "注册已关闭，请使用邮箱验证注册");
    }

    /**
     * 用户登录
     */
    @Operation(summary = "用户登录")
    @PostMapping("/login")
    public Result<UserLoginResponse> login(@Valid @RequestBody UserLoginRequest request) {
        UserLoginResponse response = sysUserService.login(request);
        return Result.success(response);
    }

    /**
     * 用户登出
     */
    @Operation(summary = "用户登出")
    @PostMapping("/logout")
    public Result<Void> logout(@RequestHeader("Authorization") String authHeader) {
        jwtUtils.logout(bearer(authHeader), false);
        return Result.success("登出成功", null);
    }

    @Operation(summary = "登出其他设备")
    @PostMapping("/logout-other-devices")
    public Result<Void> logoutOtherDevices(@RequestHeader("Authorization") String authHeader) {
        jwtUtils.logout(bearer(authHeader), true);
        return Result.success("其他设备已登出", null);
    }

    @Operation(summary = "获取设备数量")
    @GetMapping("/devices")
    public Result<Integer> getDeviceCount() {
        return Result.success(jwtUtils.getUserDeviceCount(SecurityUtils.getCurrentUserId()));
    }

    private String bearer(String header) {
        if (header == null || !header.startsWith("Bearer ")) {
            throw new BusinessException(401, "请重新登录");
        }
        return header.substring(7);
    }

    /**
     * 根据ID查询用户
     */
    @Operation(summary = "根据ID查询用户")
    @GetMapping("/{id}")
    public Result<UserVO> getById(@PathVariable Long id) {
        UserVO userVO = sysUserService.getUserById(id);
        if (userVO == null) {
            throw new BusinessException(404, "用户不存在");
        }

        // 仅用户本人或管理员可见敏感信息（邮箱、角色）
        Long currentUserId = SecurityUtils.getCurrentUserIdOrNull();
        boolean isOwner = currentUserId != null && currentUserId.equals(id);
        boolean isAdmin = SecurityUtils.isCurrentUserAdmin();
        if (!isOwner && !isAdmin) {
            userVO.setEmail(null);
            userVO.setRole(null);
        }

        return Result.success(userVO);
    }

    /**
     * 刷新Token
     */
    @Operation(summary = "刷新Token")
    @PostMapping("/refresh")
    public Result<UserLoginResponse> refreshToken(@RequestHeader("Authorization") String authHeader) {
        return Result.success(jwtUtils.refreshSession(bearer(authHeader)));
    }

    /**
     * 修改密码
     */
    @RequiresAuth
    @Operation(summary = "修改密码")
    @PutMapping("/password")
    public Result<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        Long userId = SecurityUtils.getCurrentUserId();
        sysUserService.changePassword(userId, request.getOldPassword(), request.getNewPassword());
        return Result.success("密码修改成功", null);
    }

    /**
     * 搜索用户
     */
    @Operation(summary = "搜索用户")
    @GetMapping("/search")
    public Result<IPage<UserVO>> searchUsers(@Valid UserSearchRequest request) {
        IPage<UserVO> result = sysUserService.searchUsers(request);
        return Result.success(result);
    }

    /**
     * 修改用户资料
     */
    @RequiresAuth
    @Operation(summary = "修改用户资料")
    @PutMapping("/profile")
    public Result<Void> updateProfile(@Valid @RequestBody UserProfileRequest request) {
        Long userId = SecurityUtils.getCurrentUserId();
        sysUserService.updateUserProfile(userId, request.getNickname(), request.getBio());
        return Result.success("资料修改成功", null);
    }

    /**
     * 修改头像
     */
    @Value("${avatar.allowed-domains:localhost,127.0.0.1}")
    private String allowedAvatarDomainsConfig;

    @RequiresAuth
    @Operation(summary = "修改头像")
    @PutMapping("/avatar")
    public Result<Void> updateAvatar(@RequestParam String avatar) {
        Long userId = SecurityUtils.getCurrentUserId();
        if (avatar == null || avatar.trim().isEmpty()) {
            throw new BusinessException(400, "头像URL不能为空");
        }
        validateImageUrl(avatar, "头像URL");
        sysUserService.updateAvatar(userId, avatar);
        return Result.success("头像修改成功", null);
    }

    /**
     * 修改封面图
     */
    @RequiresAuth
    @Operation(summary = "修改封面图")
    @PutMapping("/cover-image")
    public Result<Void> updateCoverImage(@RequestParam String coverImage) {
        Long userId = SecurityUtils.getCurrentUserId();
        if (!coverImage.isBlank()) validateImageUrl(coverImage, "封面图URL");
        sysUserService.updateCoverImage(userId, coverImage);
        return Result.success("封面图修改成功", null);
    }

    private void validateImageUrl(String url, String fieldName) {
        if (url == null || url.trim().isEmpty()) {
            throw new BusinessException(400, fieldName + "不能为空");
        }
        if (url.length() > 2048) {
            throw new BusinessException(400, fieldName + "长度不能超过2048字符");
        }
        // 允许相对路径（本地上传）和绝对URL（CDN）
        if (url.startsWith("/") && !url.startsWith("//") && !url.contains("\\")) {
            return;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw new BusinessException(400, fieldName + "格式无效");
        }
        try {
            URL parsedUrl = new URL(url);
            String host = parsedUrl.getHost().toLowerCase();
            List<String> allowedDomains = Arrays.asList(allowedAvatarDomainsConfig.split(","));
            boolean allowed = allowedDomains.stream().anyMatch(domain ->
                    host.equals(domain.trim()) || host.endsWith("." + domain.trim()));
            if (!allowed) {
                throw new BusinessException(400, fieldName + "域名不在允许范围内");
            }
        } catch (java.net.MalformedURLException e) {
            throw new BusinessException(400, fieldName + "格式无效");
        }
    }
}
