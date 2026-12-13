package com.example.edu_project.config.db;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.example.edu_project.entity.SysUser;
import com.example.edu_project.mapper.SysUserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.sql.Connection;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BootstrapTest {
    @Test
    void newSiteRejectsAnUnusablePassword() {
        for (String password : new String[]{"", "123456789012", "A1b".repeat(17), "Aa3".repeat(2) + "校".repeat(25)}) {
            var users = mock(SysUserMapper.class);
            var initial = new DataInitializer(users, mock(PasswordEncoder.class), password);
            assertThrows(IllegalStateException.class, initial::afterSingletonsInstantiated);
            verify(users, never()).insert(any(SysUser.class));
        }
    }

    @Test
    void restartingDoesNotOverwriteAnExistingAdmin() {
        var users = mock(SysUserMapper.class);
        var admin = new SysUser();
        admin.setRole("admin");
        when(users.selectOne(any(Wrapper.class))).thenReturn(admin);
        new DataInitializer(users, mock(PasswordEncoder.class), "").afterSingletonsInstantiated();
        verify(users, never()).insert(any(SysUser.class));
    }

    @Test
    void aSchemaErrorDoesNotLeavePartiallyCreatedTables(@org.junit.jupiter.api.io.TempDir java.nio.file.Path work)
            throws Exception {
        var ds = new DriverManagerDataSource("jdbc:sqlite:" + work.resolve("bootstrap.db"));
        try (Connection connection = ds.getConnection(); var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE blog_post (id INTEGER PRIMARY KEY)");
            assertThrows(IllegalStateException.class, () -> DatabaseConfig.initSqliteSchema(ds));
            try (var results = statement.executeQuery(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='sys_user'")) {
                assertTrue(results.next());
                assertEquals(0, results.getInt(1));
            }
        }
    }
}
