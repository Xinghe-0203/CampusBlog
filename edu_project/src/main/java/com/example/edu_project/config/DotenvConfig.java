package com.example.edu_project.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/** Load one UTF-8 Java Properties file without mutating global JVM state. */
public final class DotenvConfig {
    private DotenvConfig() {}

    public static Map<String, Object> load(Path path) {
        Map<String, Object> defaults = new HashMap<>();
        defaults.put("DB_TYPE", "sqlite");
        if (Files.notExists(path)) return defaults;
        var properties = new Properties();
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException("无法读取启动目录的 .env，请检查权限与 UTF-8 格式", e);
        }
        for (String key : properties.stringPropertyNames()) {
            if (!key.matches("[A-Z][A-Z0-9_]*")) {
                throw new IllegalStateException(".env 只接受大写 KEY=VALUE，不使用 export 或前置选项");
            }
            String value = properties.getProperty(key);
            if (!value.isBlank()) defaults.put(key, value);
        }
        if (defaults.containsKey("SPRING_PROFILES_ACTIVE")) {
            defaults.put("spring.profiles.active", defaults.get("SPRING_PROFILES_ACTIVE"));
        }
        return defaults;
    }
}
