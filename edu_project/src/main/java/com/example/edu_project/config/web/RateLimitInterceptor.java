package com.example.edu_project.config.web;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** 单实例固定窗口。只缓存计数，授权、可见性和响应数据仍由每次请求独立处理。 */
@Component
public class RateLimitInterceptor implements HandlerInterceptor {
    private static final long WINDOW_SECONDS = 60;
    private record Bucket(String ip, String route, boolean read) {}

    private final Cache<Bucket, AtomicInteger> requestCounts = Caffeine.newBuilder()
            .expireAfterWrite(WINDOW_SECONDS, TimeUnit.SECONDS)
            .maximumSize(50_000)
            .build();
    private final String apiPrefix;
    private final Map<String, Integer> routes;
    private final Map<String, Integer> feedReads;

    public RateLimitInterceptor(RateLimitProperties properties, @Value("${campus.api-prefix:}") String apiPrefix) {
        this.apiPrefix = apiPrefix;
        this.routes = properties.routes();
        this.feedReads = properties.feedReads();
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equals(request.getMethod())) return true;
        boolean read = "GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod());
        String path = request.getRequestURI().substring(request.getContextPath().length());
        // 优先使用 MVC 已匹配的路由，查询参数、分页和排序不创建新额度。
        Object matched = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String route = matched == null ? path : matched.toString();
        if (!route.startsWith(apiPrefix + "/")) return true;
        route = route.substring(apiPrefix.length());

        Integer feedLimit = read ? feedReads.get(route) : null;
        Integer limit = feedLimit == null ? routes.get(route) : feedLimit;
        if (limit == null) {
            int slash = route.indexOf('/', 1);
            if (slash < 0) return true;
            limit = routes.get(route.substring(0, slash));
            if (limit == null) return true;
        }

        // 列表使用路由额度；详情、互动等仍按具体资源计数。所有写方法共享同一路径的写额度。
        Bucket key = new Bucket(getClientIp(request), feedLimit != null ? route : path, read);
        AtomicInteger count = requestCounts.get(key, ignored -> new AtomicInteger());
        if (count.incrementAndGet() <= limit) return true;

        long age = requestCounts.policy().expireAfterWrite().orElseThrow()
                .ageOf(key, TimeUnit.SECONDS).orElse(WINDOW_SECONDS);
        response.setStatus(429);
        response.setHeader("Retry-After", Long.toString(Math.max(1L, WINDOW_SECONDS - age)));
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":429,\"message\":\"请求过于频繁，请稍后再试\"}");
        return false;
    }

    private String getClientIp(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        String xRealIp = request.getHeader("X-Real-IP");

        if (xForwardedFor != null && !xForwardedFor.isEmpty()) {
            String firstIp = xForwardedFor.split(",")[0].trim();
            if (isTrustedProxy(remoteAddr)) {
                return firstIp;
            }
        }

        if (xRealIp != null && !xRealIp.isEmpty()) {
            if (isTrustedProxy(remoteAddr)) {
                return xRealIp;
            }
        }

        return remoteAddr;
    }

    private boolean isTrustedProxy(String addr) {
        if (addr == null) {
            return false;
        }
        if (addr.startsWith("10.")) {
            return true;
        }
        if (addr.startsWith("192.168.")) {
            return true;
        }
        if (addr.equals("127.0.0.1") || addr.equals("0:0:0:0:0:0:0:1") || addr.equals("::1")) {
            return true;
        }
        if (addr.startsWith("172.")) {
            try {
                int secondOctet = Integer.parseInt(addr.split("\\.")[1]);
                return secondOctet >= 16 && secondOctet <= 31;
            } catch (Exception e) {
                return false;
            }
        }
        return false;
    }
}