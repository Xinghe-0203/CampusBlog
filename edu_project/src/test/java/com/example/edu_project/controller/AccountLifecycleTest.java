package com.example.edu_project.controller;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.dto.auth.UserLoginRequest;
import com.example.edu_project.dto.auth.UserRegisterRequest;
import com.example.edu_project.entity.SysUser;
import com.example.edu_project.mapper.SysUserMapper;
import com.example.edu_project.service.auth.SysUserService;
import com.example.edu_project.utils.DeviceSessions;
import com.example.edu_project.utils.JwtCodec;
import com.example.edu_project.utils.JwtUtils;
import com.example.edu_project.utils.UserConverter;
import com.example.edu_project.vo.user.UserLoginResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 不用测试级回滚掩盖真实提交与同一刷新令牌的竞争。 */
@SpringBootTest(properties = "bcrypt.strength=4")
@AutoConfigureMockMvc
class AccountLifecycleTest {
    @Autowired SysUserService accounts;
    @Autowired SysUserMapper users;
    @Autowired JwtUtils sessions;
    @Autowired JwtCodec codec;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    private final String username = "c" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    private final String password = "LocalOnly-8320";
    private Long userId;

    @BeforeEach void prepare() {
        UserRegisterRequest request = new UserRegisterRequest();
        request.setUsername(username);
        request.setEmail(username + "@example.com");
        request.setPassword(password);
        userId = accounts.register(request).getId();
    }

    @AfterEach void cleanup() {
        if (userId == null) return;
        sessions.revokeAllUserTokens(userId);
        jdbc.update("DELETE FROM sys_user WHERE id = ?", userId);
    }

    private UserLoginRequest credentials(String password) {
        UserLoginRequest input = new UserLoginRequest();
        input.setUsername(username);
        input.setPassword(password);
        return input;
    }

    private UserLoginResponse login() { return accounts.login(credentials(password)); }

    @Test void browserLoginRefreshLogout() throws Exception {
        var response = mvc.perform(post("/user/login").contentType("application/json")
                        .content(json.writeValueAsBytes(credentials(password))))
                .andExpect(status().isOk()).andReturn().getResponse();
        JsonNode first = json.readTree(response.getContentAsByteArray()).get("data");
        String oldAccess = first.get("token").asText();
        String oldRefresh = first.get("refreshToken").asText();
        mvc.perform(get("/user/devices").header("Authorization", "Bearer " + oldAccess))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(1));
        mvc.perform(get("/user/devices").header("Authorization", "Bearer " + oldRefresh))
                .andExpect(status().isUnauthorized());
        var refreshed = mvc.perform(post("/user/refresh").header("Authorization", "Bearer " + oldRefresh))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.username").value(username))
                .andReturn().getResponse();
        JsonNode next = json.readTree(refreshed.getContentAsByteArray()).get("data");
        mvc.perform(get("/user/devices").header("Authorization", "Bearer " + oldAccess))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/user/refresh").header("Authorization", "Bearer " + oldRefresh))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/user/logout").header("Authorization", "Bearer " + next.get("token").asText()))
                .andExpect(status().isOk());
        mvc.perform(post("/user/refresh").header("Authorization", "Bearer " + next.get("refreshToken").asText()))
                .andExpect(status().isUnauthorized());
    }

    @Test void refreshHasOnlyOneWinner() throws Exception {
        String token = login().getRefreshToken();
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> consume = () -> {
            assertTrue(start.await(10, TimeUnit.SECONDS));
            try {
                sessions.refreshSession(token);
                return 200;
            } catch (BusinessException e) {
                return e.getCode();
            }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(consume);
            var b = pool.submit(consume);
            start.countDown();
            assertEquals(List.of(200, 401), List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS))
                    .stream().sorted().toList());
        }
        assertEquals(1, sessions.getUserDeviceCount(userId));
    }

    @Test void deviceRotationAndSelectiveLogout() {
        var first = login();
        var second = login();
        var next = sessions.refreshSession(first.getRefreshToken());
        assertEquals(2, sessions.getUserDeviceCount(userId));
        assertThrows(BusinessException.class, () -> sessions.logout(first.getToken(), true));
        assertEquals(2, sessions.getUserDeviceCount(userId));
        sessions.logout(next.getToken(), true);
        assertEquals(1, sessions.getUserDeviceCount(userId));
        assertThrows(BusinessException.class, () -> sessions.refreshSession(second.getRefreshToken()));
        assertNotNull(sessions.refreshSession(next.getRefreshToken()));
    }

    @Test void mostRecentTenDevicesSurvive() {
        var oldest = login();
        for (int i = 0; i < 10; i++) login();
        assertEquals(10, sessions.getUserDeviceCount(userId));
        assertThrows(BusinessException.class, () -> sessions.authenticate(oldest.getToken()));
        assertThrows(BusinessException.class, () -> sessions.refreshSession(oldest.getRefreshToken()));
    }

    @Test void newServiceInstanceUsesPersistedRevocation() {
        var old = login();
        JwtUtils newInstance = new JwtUtils(codec, new DeviceSessions(jdbc), users);
        assertEquals(userId, newInstance.authenticate(old.getToken()).getUserId());
        sessions.logout(old.getToken(), false);
        assertThrows(BusinessException.class, () -> newInstance.authenticate(old.getToken()));
        assertThrows(BusinessException.class, () -> newInstance.refreshSession(old.getRefreshToken()));
    }

    @Test void credentialsAreRecheckedBeforeRegistration() {
        SysUser old = users.selectById(userId);
        accounts.changePassword(userId, password, "ChangedTest-743");
        assertThrows(BusinessException.class, () -> sessions.openSession(old));
        assertEquals(0, sessions.getUserDeviceCount(userId));
    }

    @Test void changePasswordClearsEveryDevice() {
        var first = login();
        var second = login();
        accounts.changePassword(userId, password, "ChangedTest-743");
        assertEquals(0, sessions.getUserDeviceCount(userId));
        assertThrows(BusinessException.class, () -> sessions.authenticate(first.getToken()));
        assertThrows(BusinessException.class, () -> sessions.refreshSession(second.getRefreshToken()));
    }

    @Test void recoveryInvalidatesSession() {
        var old = login();
        accounts.resetPassword(username + "@example.com", "ChangedTest-743");
        assertThrows(BusinessException.class, () -> sessions.refreshSession(old.getRefreshToken()));
    }

    @Test void expiryIsEnforcedPriorToScheduledCleanup() {
        var old = login();
        jdbc.update("UPDATE sys_user_session SET expires_at=0 WHERE user_id=?", userId);
        assertEquals(0, sessions.getUserDeviceCount(userId));
        assertThrows(BusinessException.class, () -> sessions.authenticate(old.getToken()));
        assertThrows(BusinessException.class, () -> sessions.refreshSession(old.getRefreshToken()));
        sessions.cleanExpiredTokens();
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM sys_user_session WHERE user_id=?", Integer.class, userId));
    }

    @Test void disablingClearsDevicesEvenIfReEnabled() {
        var old = login();
        accounts.banUser(userId, true);
        accounts.banUser(userId, false);
        assertThrows(BusinessException.class, () -> sessions.refreshSession(old.getRefreshToken()));
    }

    @Test void roleComesFromCurrentUserNotAnOldToken() {
        var old = login();
        jdbc.update("UPDATE sys_user SET role='admin' WHERE id=?", userId);
        assertTrue(sessions.authenticate(old.getToken()).isAdmin());
        jdbc.update("UPDATE sys_user SET role='user' WHERE id=?", userId);
        assertFalse(sessions.authenticate(old.getToken()).isAdmin());
    }

    @Test void declinedRefreshRollsBackRotation() {
        var old = login();
        users.update(null, new LambdaUpdateWrapper<SysUser>().eq(SysUser::getId, userId)
                .set(SysUser::getLockUntil, LocalDateTime.now().plusMinutes(10)));
        assertEquals(403, assertThrows(BusinessException.class,
                () -> sessions.refreshSession(old.getRefreshToken())).getCode());
        jdbc.update("UPDATE sys_user SET lock_until=NULL WHERE id=?", userId);
        assertNotNull(sessions.refreshSession(old.getRefreshToken()));
    }

    @Test void failedLoginsCommitAndExpiredLocksStartNewWindow() {
        for (int i = 0; i < 5; i++) {
            var exception = assertThrows(BusinessException.class, () -> accounts.login(credentials("WrongOnly-333")));
            assertEquals(i == 4 ? 403 : 401, exception.getCode());
        }
        var blocked = users.selectById(userId);
        assertEquals(5, blocked.getLoginFailCount());
        assertNotNull(blocked.getLockUntil());
        users.update(null, new LambdaUpdateWrapper<SysUser>().eq(SysUser::getId, userId)
                .set(SysUser::getLockUntil, LocalDateTime.now().minusMinutes(1)));
        assertEquals(401, assertThrows(BusinessException.class, () -> accounts.login(credentials("WrongOnly-333"))).getCode());
        assertEquals(1, users.selectById(userId).getLoginFailCount());
        assertNotNull(login());
        assertEquals(0, users.selectById(userId).getLoginFailCount());
    }

    @Test void publicProfilesDoNotExposePrivateFields() throws Exception {
        SysUser user = users.selectById(userId);
        assertNull(UserConverter.toUserVO(user).getEmail());
        assertNull(UserConverter.toUserVO(user).getRole());
        mvc.perform(get("/user/" + userId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").doesNotExist()).andExpect(jsonPath("$.data.role").doesNotExist());
        mvc.perform(get("/user/" + userId).header("Authorization", "Bearer " + login().getToken()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.email").value(user.getEmail()));
    }

    @Test void enforceImageWidthsAndAllowCoverRemoval() {
        accounts.updateCoverImage(userId, "/uploads/c.png");
        assertNotNull(users.selectById(userId).getCoverImage());
        accounts.updateCoverImage(userId, "");
        assertNull(users.selectById(userId).getCoverImage());
        assertThrows(BusinessException.class, () -> accounts.updateAvatar(userId, "/" + "x".repeat(255)));
        assertThrows(BusinessException.class, () -> accounts.updateCoverImage(userId, "/" + "x".repeat(500)));
    }

    @Test void nicknameAndBioDoNotChangeTheVerifiedMailbox() throws Exception {
        String bearer = "Bearer " + login().getToken();
        mvc.perform(put("/user/profile").header("Authorization", bearer).contentType("application/json")
                        .content("{\"nickname\":\"Test\",\"email\":\"second@example.com\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/user/profile").header("Authorization", bearer).contentType("application/json")
                        .content("{\"nickname\":\"Test\",\"bio\":\"Campus\"}"))
                .andExpect(status().isOk());
        SysUser user = users.selectById(userId);
        assertEquals("Test", user.getNickname());
        assertEquals("Campus", user.getBio());
        assertEquals(username + "@example.com", user.getEmail());
    }

    @Test void credentialsAreNotPrintedByValueObjects() {
        UserLoginResponse response = login();
        assertFalse(response.toString().contains(response.getToken()));
        assertFalse(response.toString().contains(response.getRefreshToken()));
        assertFalse(credentials(password).toString().contains(password));
        JwtCodec.Pair pair = codec.issue(userId);
        assertFalse(pair.toString().contains(pair.access()));
        assertFalse(pair.toString().contains(pair.refresh()));
    }
}
