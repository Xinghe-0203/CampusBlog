package com.example.edu_project;

import com.example.edu_project.config.DotenvConfig;
import com.example.edu_project.config.EnvValidationConfig;
import com.example.edu_project.config.security.SecurityConfig;
import org.springframework.context.annotation.Import;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.nio.file.Path;

@SpringBootApplication(exclude = {SecurityAutoConfiguration.class, UserDetailsServiceAutoConfiguration.class})
@Import(SecurityConfig.class)
@EnableScheduling
public class EduProjectApplication {
    public static void main(String[] args) {
        var app = new SpringApplication(EduProjectApplication.class);
        // Explicit .env loading belongs to the executable, never to Spring test contexts.
        app.setDefaultProperties(DotenvConfig.load(Path.of(".env")));
        app.addInitializers(context -> EnvValidationConfig.initialize(
                context.getEnvironment(), Path.of("data", ".campus-blog")));
        app.run(args);
    }
}
