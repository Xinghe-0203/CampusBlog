package com.example.edu_project.config.db;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.edu_project.entity.SysUser;
import com.example.edu_project.mapper.SysUserMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** Both engines bootstrap the same way. Never reset an existing account during a restart. */
@Component
@ConditionalOnProperty(name = "campus.bootstrap.enabled", matchIfMissing = true)
public class DataInitializer implements SmartInitializingSingleton {
    private final SysUserMapper users;
    private final PasswordEncoder encoder;
    private final String password;

    public DataInitializer(SysUserMapper users, PasswordEncoder encoder,
                           @Value("${ADMIN_DEFAULT_PASSWORD:}") String password) {
        this.users = users;
        this.encoder = encoder;
        this.password = password;
    }

    private boolean adminExists() {
        SysUser existing = users.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, "admin"));
        if (existing != null && !"admin".equals(existing.getRole())) {
            throw new IllegalStateException("管理员用户名已被非管理员占用，请核对数据库");
        }
        return existing != null;
    }

    // Finish initialization before the embedded server begins accepting traffic.
    @Override
    public void afterSingletonsInstantiated() {
        if (adminExists()) return;
        int categories = 0;
        if (password.matches(".*[A-Z].*")) categories++;
        if (password.matches(".*[a-z].*")) categories++;
        if (password.matches(".*[0-9].*")) categories++;
        if (password.matches(".*[\\p{Punct}].*")) categories++;
        if (password.length() < 12 || password.length() > 50 || password.getBytes(StandardCharsets.UTF_8).length > 72
                || !password.equals(password.strip()) || categories < 3) {
            throw new IllegalStateException("首次启动需设置 ADMIN_DEFAULT_PASSWORD：12–50 字符，最多 72 个 UTF-8 字节，大小写字母、数字、符号至少三类");
        }
        SysUser admin = new SysUser();
        admin.setUsername("admin");
        admin.setPassword(encoder.encode(password));
        admin.setNickname("管理员");
        admin.setRole("admin");
        admin.setStatus(1);
        admin.setLoginFailCount(0);
        try {
            users.insert(admin);
        } catch (DuplicateKeyException duplicate) {
            if (!adminExists()) throw duplicate;
        }
    }
}
