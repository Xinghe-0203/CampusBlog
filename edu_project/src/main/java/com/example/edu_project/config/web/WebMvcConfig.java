package com.example.edu_project.config.web;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerTypePredicate;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Paths;
import java.util.Arrays;

/**
 * Web MVC 配置
 * 配置拦截器、静态资源映射和上传文件访问
 */
@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
public class WebMvcConfig implements WebMvcConfigurer {

    @Value("${upload.base-path:uploads}")
    private String uploadBasePath;

    @Value("${upload.root-path:#{systemProperties['user.dir']}}")
    private String uploadRootPath;

    @Value("${campus.api-prefix:}")
    private String apiPrefix;

    @Autowired
    private RateLimitInterceptor rateLimitInterceptor;

    @Autowired
    private HttpRequestLoggingInterceptor httpRequestLoggingInterceptor;

    @Override
    public void configurePathMatch(PathMatchConfigurer configurer) {
        if (!apiPrefix.isEmpty()) {
            configurer.addPathPrefix(apiPrefix, HandlerTypePredicate.forAnnotation(RestController.class));
        }
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 请求日志拦截器 - 对所有请求生效
        registry.addInterceptor(httpRequestLoggingInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                        "/uploads/**", apiPrefix + "/uploads/**", "/assets/**",
                        "/actuator/**",          // 监控端点
                        "/doc.html",             // Knife4j UI
                        "/swagger-resources/**", // Swagger资源
                        "/v3/api-docs/**"        // OpenAPI文档
                )
                .order(1); // 最高优先级

        // 限流拦截器 - 覆盖所有API路径，由拦截器内部按路径匹配合适的速率限制
        registry.addInterceptor(rateLimitInterceptor)
                .addPathPatterns(Arrays.stream(new String[]{
                        "/user/**", "/post/**", "/comment/**", "/like/**", "/collect/**",
                        "/circle/**", "/media/**", "/share/**", "/message/**", "/auth/**",
                        "/tag/**", "/topic/**", "/follow/**", "/trending/**", "/notification/**",
                        "/report/**", "/statistics/**"
                }).map(path -> apiPrefix + path).toArray(String[]::new))
                .order(2);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        var directory = Paths.get(uploadRootPath, uploadBasePath).toAbsolutePath().normalize();
        String location = directory.toUri().toString();
        if (!location.endsWith("/")) {
            location += "/";
        }
        if (apiPrefix.isEmpty()) {
            registry.addResourceHandler("/uploads/**").addResourceLocations(location);
        } else {
            registry.addResourceHandler("/uploads/**", apiPrefix + "/uploads/**")
                    .addResourceLocations(location);
        }
    }
}
