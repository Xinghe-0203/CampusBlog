package com.example.edu_project.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RuntimeConfigurationTest {
    @TempDir Path work;

    @Test
    void readsOnlyTheSelectedFileAsUtf8AndKeepsEmbeddedEquals() throws Exception {
        Path file = work.resolve(".env");
        assertEquals("sqlite", DotenvConfig.load(file).get("DB_TYPE"));
        Files.writeString(file, "DB_TYPE=mysql\nMAIL_FROM=校园软件组\nMAIL_PASSWORD=one=two\nSPRING_PROFILES_ACTIVE=prod\n");
        var values = DotenvConfig.load(file);
        assertEquals("mysql", values.get("DB_TYPE"));
        assertEquals("校园软件组", values.get("MAIL_FROM"));
        assertEquals("one=two", values.get("MAIL_PASSWORD"));
        assertEquals("prod", values.get("spring.profiles.active"));
        Files.writeString(file, "export DB_TYPE=mysql\n");
        assertThrows(IllegalStateException.class, () -> DotenvConfig.load(file));
    }

    @Test
    void invalidConfigurationFailsBeforeCreatingLocalState() {
        for (String[] invalid : List.of(
                new String[]{"SERVER_PORT", "65536"}, new String[]{"DB_TYPE", "unknown"},
                new String[]{"DB_TYPE", "mysql"}, new String[]{"DB_URL_SQLITE", "jdbc:sqlite:"},
                new String[]{"JWT_SECRET", "short"}, new String[]{"JWT_EXPIRATION", "0"},
                new String[]{"JWT_REFRESH_EXPIRATION", "not a number"})) {
            var env = new MockEnvironment().withProperty(invalid[0], invalid[1]);
            assertThrows(IllegalStateException.class, () -> EnvValidationConfig.initialize(env, work.resolve("keys")));
        }
        assertFalse(Files.exists(work.resolve("keys")));
    }

    @Test
    void localKeyPersistsAndDamageIsNotSilentlyReplaced() throws Exception {
        var first = new MockEnvironment();
        EnvValidationConfig.initialize(first, work);
        var second = new MockEnvironment();
        EnvValidationConfig.initialize(second, work);
        assertEquals(first.getRequiredProperty("jwt.secret"), second.getRequiredProperty("jwt.secret"));
        Path key = work.resolve("jwt.key");
        assertEquals(64, Files.size(key));
        Files.writeString(key, "damaged");
        assertThrows(IllegalStateException.class, () -> EnvValidationConfig.initialize(new MockEnvironment(), work));
        assertEquals("damaged", Files.readString(key));
    }

    @Test
    void explicitKeyDoesNotWriteToLocalDisk() {
        var env = new MockEnvironment().withProperty("JWT_SECRET", "x".repeat(32));
        EnvValidationConfig.initialize(env, work);
        assertFalse(Files.exists(work.resolve("jwt.key")));
    }
}
