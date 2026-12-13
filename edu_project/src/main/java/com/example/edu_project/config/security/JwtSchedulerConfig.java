package com.example.edu_project.config.security;

import com.example.edu_project.utils.JwtUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * JWT相关定时任务配置
 */
@Component
@EnableScheduling
public class JwtSchedulerConfig {

    @Autowired
    private JwtUtils jwtUtils;

    /** 分批清理过期设备，避免在请求路径扫描会话表。 */
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void cleanExpiredTokens() {
        jwtUtils.cleanExpiredTokens();
    }
}
