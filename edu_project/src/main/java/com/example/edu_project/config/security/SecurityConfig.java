package com.example.edu_project.config.security;

import com.example.edu_project.controller.CampusSpaController;
import com.example.edu_project.utils.LogUtils;
import com.example.edu_project.utils.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * Spring Security 配置类
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    @Autowired
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    /**
     * CORS 允许的来源列表
     * 可通过环境变量 CORS_ALLOWED_ORIGINS 配置，多个来源用逗号分隔
     * 示例: http://localhost:8080,http://127.0.0.1:8080,https://campus.example.org
     */
    @Value("${cors.allowed-origins:http://localhost:3000,http://localhost:8825,http://127.0.0.1:3000,http://127.0.0.1:8825}")
    private String allowedOrigins;

    @Value("${campus.api-prefix:}")
    private String apiPrefix;

    private String[] api(String... paths) {
        return Arrays.stream(paths).map(path -> apiPrefix + path).toArray(String[]::new);
    }

    @Value("${bcrypt.strength:12}")
    private int bcryptStrength;

    @Bean
    public BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(bcryptStrength);
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        List<String> origins = Arrays.asList(allowedOrigins.split(","));
        for (String origin : origins) {
            String trimmed = origin.trim();
            if (!trimmed.isEmpty()) {
                if (trimmed.endsWith("*")) {
                    log.warn("CORS 配置包含通配符，已拒绝: {}", trimmed);
                    continue;
                }
                configuration.addAllowedOriginPattern(trimmed);
            }
        }
        configuration.addAllowedHeader("Authorization");
        configuration.addAllowedHeader("Content-Type");
        configuration.addAllowedHeader("Refresh-Token");
        configuration.addAllowedHeader("X-Requested-With");
        configuration.addAllowedHeader("X-Trace-Id");
        configuration.addAllowedHeader("X-XSRF-TOKEN");
        configuration.addAllowedMethod(HttpMethod.GET);
        configuration.addAllowedMethod(HttpMethod.POST);
        configuration.addAllowedMethod(HttpMethod.PUT);
        configuration.addAllowedMethod(HttpMethod.DELETE);
        configuration.addAllowedMethod(HttpMethod.PATCH);
        configuration.addAllowedMethod(HttpMethod.OPTIONS);
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    /**
     * 记录管理员操作审计日志
     */
    private void logAdminOperation(String action, HttpServletRequest request) {
        Long userId = SecurityUtils.getCurrentUserIdOrNull();
        String clientIp = LogUtils.getClientIp(request);
        String uri = request.getRequestURI();
        String method = request.getMethod();
        LogUtils.logSecurityEvent("ADMIN_OPERATION",
                "action=" + action + ", uri=" + uri + ", method=" + method + ", userId=" + (userId != null ? userId : "anonymous"),
                clientIp);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            // CSRF disabled原因: 本系统使用JWT Bearer Token认证，token通过Authorization header传递
            // 浏览器同源策略阻止跨域网站读取Authorization header，因此CSRF攻击不可行
            // 如未来改用Cookie认证，需重新启用CSRF保护
            .csrf(csrf -> csrf.disable())
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .headers(headers -> headers
                .frameOptions(frameOptions -> frameOptions.deny())
                .referrerPolicy(referrer -> referrer
                    .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                .permissionsPolicy(permissions -> permissions
                    .policy("camera=(), geolocation=(), microphone=(), payment=(), usb=()"))
            )
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(exception -> exception
                .authenticationEntryPoint((request, response, authException) -> {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setCharacterEncoding("UTF-8");
                    String json = "{\"code\":401,\"message\":\"认证失败，请先登录\"}";
                    response.getWriter().write(json);
                    response.getWriter().flush();
                    LogUtils.logSecurityEvent("AUTH_ENTRY_POINT", authException.getMessage(),
                            LogUtils.getClientIp(request));
                })
                .accessDeniedHandler((request, response, accessDeniedException) -> {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setCharacterEncoding("UTF-8");
                    String json = "{\"code\":403,\"message\":\"权限不足，拒绝访问\"}";
                    response.getWriter().write(json);
                    response.getWriter().flush();
                    LogUtils.logSecurityEvent("ACCESS_DENIED", accessDeniedException.getMessage(),
                            LogUtils.getClientIp(request));
                })
            )
            .authorizeHttpRequests(authorize -> {
                // The shell contains no user data; requests under /api still use the rules below.
                if (!apiPrefix.isEmpty()) {
                    authorize.requestMatchers(HttpMethod.GET, CampusSpaController.SHELL_ROUTES).permitAll()
                            .requestMatchers(HttpMethod.HEAD, CampusSpaController.SHELL_ROUTES).permitAll()
                            .requestMatchers(HttpMethod.GET, CampusSpaController.STATIC_ROUTES).permitAll()
                            .requestMatchers(HttpMethod.HEAD, CampusSpaController.STATIC_ROUTES).permitAll();
                }
                authorize
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                .requestMatchers("/error", "/error/**").permitAll()
                .requestMatchers(HttpMethod.POST, api("/user/register", "/user/login", "/user/refresh",
                        "/auth/register/send-code", "/auth/register/verify", "/auth/password/send-code")).permitAll()
                .requestMatchers(HttpMethod.PUT, api("/auth/password/reset-password")).permitAll()
                .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                .requestMatchers(HttpMethod.GET, "/uploads/**").permitAll()
                .requestMatchers(HttpMethod.GET, api("/uploads/**")).permitAll()
                .requestMatchers(HttpMethod.HEAD, "/uploads/**").permitAll()
                .requestMatchers(HttpMethod.HEAD, api("/uploads/**")).permitAll()
                .requestMatchers("/doc.html", "/swagger-ui/**", "/v3/api-docs/**", "/swagger-resources/**", "/webjars/**").permitAll()
                .requestMatchers(api("/admin/**")).hasRole("admin")
                .requestMatchers(HttpMethod.GET, api("/post/{id:[0-9]+}")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/post/list")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/post/search/**")).permitAll()
                .requestMatchers(HttpMethod.PUT, api("/post/{id}/view")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/comment/post/**")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/comment/{id}")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/like/*/status")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/collect/*/status")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/tag/**")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/follow/*/status")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/trending/**")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/circle/feed/recommend")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/circle/post/**")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/circle/like/check/**")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/circle/comment/**")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/circle/search")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/circle/user/**")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/share/count/**")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/follow/followers/**")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/follow/following/**")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/follow/counts/**")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/topic/**")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/user/{id:[0-9]+}")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/user/search")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/statistics/community")).permitAll()
                .requestMatchers(HttpMethod.GET, api("/media/post/**")).permitAll()
                .requestMatchers(api("/follow/**")).authenticated()
                .requestMatchers(HttpMethod.POST, api("/post/**")).authenticated()
                .requestMatchers(HttpMethod.PUT, api("/post/**")).authenticated()
                .requestMatchers(HttpMethod.DELETE, api("/post/**")).authenticated()
                .anyRequest().authenticated();
            })
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

}