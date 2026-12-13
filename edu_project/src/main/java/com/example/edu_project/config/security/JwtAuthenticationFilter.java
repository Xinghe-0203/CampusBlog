package com.example.edu_project.config.security;

import com.example.edu_project.common.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import com.example.edu_project.utils.JwtUtils;
import com.example.edu_project.utils.LogUtils;
import com.example.edu_project.utils.UserContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * JWT 认证过滤器
 * 每次请求都检查 Authorization Header 中的 Token
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    @Autowired
    private JwtUtils jwtUtils;

    @Value("${campus.api-prefix:}")
    private String apiPrefix;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            // 如果请求携带 X-Trace-Id，预置到 MDC 中供 initMdc 使用
            String traceId = request.getHeader("X-Trace-Id");
            if (traceId != null && !traceId.isEmpty()) {
                MDC.put(LogUtils.TRACE_ID, traceId);
            }
            LogUtils.initMdc();

            String token = jwtUtils.extractTokenFromRequest(request);

            String path = request.getRequestURI().substring(request.getContextPath().length());
            boolean refresh = "POST".equals(request.getMethod()) && (apiPrefix + "/user/refresh").equals(path);
            // 刷新令牌只由刷新端点校验，不将它放进 SecurityContext。
            if (StringUtils.hasText(token) && !refresh) {
                try {
                    UserContext account = jwtUtils.authenticate(token);
                    LogUtils.setUserContext(account.getUserId(), null);
                    List<GrantedAuthority> authorities = Collections.singletonList(
                            new SimpleGrantedAuthority("ROLE_" + account.getRole()));
                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(account, null, authorities);
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                } catch (BusinessException ex) {
                    reject(response, 401, "登录状态失效，请重新登录");
                    return;
                } catch (DataAccessException ex) {
                    log.warn("会话校验暂时不可用");
                    reject(response, 503, "会话校验暂时不可用");
                    return;
                }
            }

            filterChain.doFilter(request, response);
        } finally {
            LogUtils.clearMdc();
        }
    }

    private void reject(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":" + status + ",\"message\":\"" + message + "\"}");
    }
}
