package com.example.edu_project.config.web;

import com.example.edu_project.entity.SysUser;
import com.example.edu_project.mapper.SysUserMapper;
import com.example.edu_project.utils.JwtUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"campus.api-prefix=/api", "rate-limit.circle-read=14", "rate-limit.circle-post=2"})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class RateLimitInterceptorTest {
    @Autowired MockMvc web;
    @Autowired JwtUtils sessions;
    @Autowired SysUserMapper accounts;

    @Test
    @Transactional
    void packagedFeedSharesOneQuotaAcrossFiltersButNotContentAcrossReaders() throws Exception {
        SysUser member = new SysUser();
        member.setUsername("ratetest");
        member.setPassword("fixture");
        member.setRole("user");
        member.setStatus(1);
        accounts.insert(member);
        String bearer = "Bearer " + sessions.openSession(member).getToken();
        String publish = "/api/circle/post";
        String feed = "/api/circle/feed/recommend";
        for (int scope : new int[]{0, 2}) {
            web.perform(post(publish).header("Authorization", bearer).contentType("application/json")
                    .content("""
                            {"content":"limit-visibility-fixture","visibility":%d}
                            """.formatted(scope))).andExpect(status().isOk());
        }
        web.perform(post(publish).header("Authorization", bearer).contentType("application/json")
                .content("{\"content\":\"extra\"}")).andExpect(status().isTooManyRequests());
        web.perform(get("/api/circle/feed/following")).andExpect(status().isUnauthorized());
        web.perform(get("/api/circle/bookmarks")).andExpect(status().isUnauthorized());

        web.perform(get(feed).param("keyword", "limit-visibility-fixture").header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(2));
        for (int i = 1; i < 14; i++) {
            web.perform(get(feed).param("keyword", "limit-visibility-fixture")
                            .param("sort", i % 2 == 0 ? "latest" : "hot"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1));
        }
        web.perform(get(feed).param("pageNum", "2")).andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After")).andExpect(jsonPath("$.code").value(429));
    }

    @Test
    void readAndWriteOnOneResourceHaveSeparateCounters() throws Exception {
        RateLimitProperties properties = new RateLimitProperties();
        properties.setCircleGeneral(2);
        var limiter = new RateLimitInterceptor(properties, "/api");
        String path = "/api/circle/post/17";
        assertTrue(accepts(limiter, "GET", path));
        assertTrue(accepts(limiter, "HEAD", path));
        assertFalse(accepts(limiter, "GET", path));
        assertTrue(accepts(limiter, "PUT", path));
        assertTrue(accepts(limiter, "DELETE", path));
        assertFalse(accepts(limiter, "PUT", path));
        assertTrue(accepts(limiter, "GET", "/api/circle/post/18"));
    }

    @Test
    void defaultBudgetsAndUnprefixedRulesStayBounded() throws Exception {
        var limiter = new RateLimitInterceptor(new RateLimitProperties(), "");
        budget(limiter, "GET", "/circle/feed/recommend", 120);
        budget(limiter, "GET", "/circle/bookmarks/status", 120);
        budget(limiter, "GET", "/post/list", 120);
        budget(limiter, "POST", "/post", 10);
        budget(limiter, "POST", "/circle/post", 10);
        budget(limiter, "POST", "/report", 10);
        budget(limiter, "POST", "/auth/register/send-code", 3);
        budget(limiter, "POST", "/user/login", 10);
        budget(limiter, "PUT", "/auth/password/reset-password", 5);
    }

    @Test
    void customApiPrefixUsesTheSameExactRouteAndIgnoresPreflight() throws Exception {
        var limiter = new RateLimitInterceptor(new RateLimitProperties(), "/backend/v2");
        String path = "/backend/v2/circle/feed/following";
        assertTrue(accepts(limiter, "OPTIONS", path));
        budget(limiter, "GET", path, 120);
        budget(limiter, "POST", "/backend/v2/auth/password/send-code", 3);
    }

    private void budget(RateLimitInterceptor limiter, String method, String path, int limit) throws Exception {
        for (int i = 0; i < limit; i++) assertTrue(accepts(limiter, method, path));
        assertFalse(accepts(limiter, method, path));
    }

    private boolean accepts(RateLimitInterceptor limiter, String method, String path) throws Exception {
        var request = new MockHttpServletRequest(method, path);
        var response = new MockHttpServletResponse();
        boolean result = limiter.preHandle(request, response, this);
        if (!result) {
            assertEquals(429, response.getStatus());
            long seconds = Long.parseLong(response.getHeader("Retry-After"));
            assertTrue(seconds > 0 && seconds <= 60);
        }
        return result;
    }
}
