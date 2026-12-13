package com.example.edu_project.utils;

import com.example.edu_project.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static com.example.edu_project.utils.JwtCodec.Kind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class JwtUtilsTest {
    private final String secret = "test-credential-only-for-campus-auth-unit-tests";
    private final JwtCodec codec = new JwtCodec(secret, 3_600_000, 86_400_000);
    private final JwtCodec.Pair pair = codec.issue(42L);

    @Test void accessCarriesIdentity() {
        assertEquals(new JwtCodec.Identity(42L, pair.accessId()), codec.decode(pair.access(), ACCESS));
    }

    @Test void refreshCarriesIdentity() {
        assertEquals(new JwtCodec.Identity(42L, pair.refreshId()), codec.decode(pair.refresh(), REFRESH));
    }

    @Test void sameSecondDoesNotCollapseDevices() {
        JwtCodec.Pair next = codec.issue(42L);
        assertNotEquals(next.access(), pair.access());
        assertNotEquals(next.refresh(), pair.refresh());
        assertNotEquals(pair.refreshId(), pair.accessId());
    }

    @Test void refreshIsNotAnAccessToken() {
        assertThrows(BusinessException.class, () -> codec.decode(pair.refresh(), ACCESS));
    }

    @Test void accessIsNotARefreshToken() {
        assertThrows(BusinessException.class, () -> codec.decode(pair.access(), REFRESH));
    }

    @Test void rejectInvalidSignatures() {
        JwtCodec another = new JwtCodec(secret + "-other", 1000, 2000);
        assertThrows(BusinessException.class, () -> another.decode(pair.access(), ACCESS));
    }

    @Test void rejectInvalidInput() {
        for (String value : new String[]{null, " ", "not.a.token"}) {
            assertEquals(401, assertThrows(BusinessException.class, () -> codec.decode(value, ACCESS)).getCode());
        }
    }

    @Test void noShortSecrets() {
        assertThrows(IllegalStateException.class, () -> new JwtCodec("short", 1000, 2000));
    }

    @Test void validateDurations() {
        assertThrows(IllegalStateException.class, () -> new JwtCodec(secret, 0, 2000));
        assertThrows(IllegalStateException.class, () -> new JwtCodec(secret, 2000, 1000));
    }

    @Test void extractBearerHeader() {
        JwtUtils tokens = new JwtUtils(codec, mock(DeviceSessions.class), null);
        MockHttpServletRequest request = new MockHttpServletRequest();
        assertNull(tokens.extractTokenFromRequest(request));
        request.addHeader("Authorization", "Bearer " + pair.access());
        assertEquals(pair.access(), tokens.extractTokenFromRequest(request));
    }
}
