package com.example.edu_project.config;

import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** Called after Spring has resolved the active profile but before opening a database. */
public final class EnvValidationConfig {
    private EnvValidationConfig() {}

    public static void initialize(ConfigurableEnvironment env, Path directory) {
        List<String> errors = new ArrayList<>();
        String type = env.getProperty("DB_TYPE", "sqlite");
        if ("mysql".equalsIgnoreCase(type)) {
            for (String field : List.of("DB_HOST", "DB_USERNAME", "DB_NAME")) {
                if (env.getProperty(field, "").isBlank()) errors.add(field);
            }
            if (env.getProperty("DB_PASSWORD", "").strip().length() < 8) errors.add("DB_PASSWORD (至少 8 位)");
            number(env, "DB_PORT", "3306", 65535, errors);
        } else if ("sqlite".equalsIgnoreCase(type)) {
            String url = env.getProperty("DB_URL_SQLITE", "jdbc:sqlite:campus_blog.db");
            if (!url.startsWith("jdbc:sqlite:") || url.substring("jdbc:sqlite:".length()).isBlank()) {
                errors.add("DB_URL_SQLITE");
            }
        } else {
            errors.add("DB_TYPE (仅 sqlite 或 mysql)");
        }
        number(env, "SERVER_PORT", "8825", 65535, errors);
        number(env, "JWT_EXPIRATION", "86400000", Long.MAX_VALUE, errors);
        number(env, "JWT_REFRESH_EXPIRATION", "604800000", Long.MAX_VALUE, errors);
        String secret = env.getProperty("JWT_SECRET", "");
        if (!secret.isBlank() && secret.strip().length() < 32) errors.add("JWT_SECRET (至少 32 位)");
        if (!errors.isEmpty()) throw new IllegalStateException("请检查配置：" + String.join(", ", errors));
        if (secret.isBlank()) {
            String key = readOrCreateKey(directory);
            env.getPropertySources().addFirst(new MapPropertySource("campus.local.jwt",
                    Map.of("JWT_SECRET", key, "jwt.secret", key)));
        }
    }

    private static void number(ConfigurableEnvironment env, String key, String fallback, long max, List<String> errors) {
        try {
            long value = Long.parseLong(env.getProperty(key, fallback));
            if (value <= 0 || value > max) errors.add(key);
        } catch (NumberFormatException invalid) {
            errors.add(key);
        }
    }

    private static synchronized String readOrCreateKey(Path directory) {
        Path file = directory.resolve("jwt.key");
        try {
            if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(
                        PosixFilePermissions.fromString("rwx------")));
            } else {
                Files.createDirectories(directory);
            }
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("密钥目录不是普通目录");
            }
            // Do not publish a half-written key or replace another process's key at first startup.
            try (FileChannel channel = FileChannel.open(directory.resolve(".key.lock"),
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                 var ignored = channel.lock()) {
                if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                    byte[] random = new byte[32];
                    new SecureRandom().nextBytes(random);
                    Path tmp = Files.createTempFile(directory, ".jwt-", ".tmp");
                    try {
                        Files.writeString(tmp, HexFormat.of().formatHex(random), StandardCharsets.US_ASCII);
                        Files.move(tmp, file);
                    } finally {
                        Files.deleteIfExists(tmp);
                    }
                }
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > 128) {
                    throw new IOException("密钥路径或大小不正确");
                }
                String key = Files.readString(file, StandardCharsets.US_ASCII).strip();
                if (!key.matches("[0-9a-f]{64}")) throw new IOException("密钥损坏，请从备份恢复");
                return key;
            }
        } catch (IOException e) {
            throw new IllegalStateException("无法读取或持久化 " + file + "，请检查运行目录权限和备份", e);
        }
    }
}
