package com.example.edu_project.controller;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Entry document for Vue history routes. API, uploads and asset URLs never fall back to HTML. */
@Controller
@ConditionalOnProperty(name = "campus.api-prefix", havingValue = "/api")
public class CampusSpaController {
    public static final String POST = "/post/{id}";
    public static final String POST_EDIT = "/post-edit";
    public static final String POST_EDIT_ITEM = "/post-edit/{id}";
    public static final String CIRCLE = "/circle";
    public static final String CIRCLE_ITEM = "/circle/{id}";
    public static final String CIRCLE_WRITE = "/circle/post/edit/{id}";
    public static final String ADMIN = "/admin";
    public static final String ADMIN_PAGE = "/admin/{section:users|posts|circle|tags|topics|reports|statistics}";

    public static final String[] SHELL_ROUTES = {
            "/", "/index.html", "/login", "/register", "/password-reset", "/search", "/trending",
            "/topic/{id}", "/tag/{id}", "/report/{type}/{id}", POST, POST_EDIT, POST_EDIT_ITEM,
            "/hot-posts", CIRCLE, CIRCLE_ITEM, CIRCLE_WRITE, ADMIN, ADMIN_PAGE, "/profile", "/profile-edit",
            "/user/{id}", "/password-change", "/drafts", "/collections", "/following",
            "/followers", "/my-reports", "/notifications", "/messages"
    };
    public static final String[] STATIC_ROUTES = {
            "/assets/**", "/favicon.svg", "/default-avatar.png", "/default-cover.jpg", "/default-image.png"
    };

    @GetMapping(value = {
            "/", "/index.html", "/login", "/register", "/password-reset", "/search", "/trending",
            "/topic/{id}", "/tag/{id}", "/report/{type}/{id}", POST, POST_EDIT, POST_EDIT_ITEM,
            "/hot-posts", CIRCLE, CIRCLE_ITEM, CIRCLE_WRITE, ADMIN, ADMIN_PAGE, "/profile", "/profile-edit",
            "/user/{id}", "/password-change", "/drafts", "/collections", "/following",
            "/followers", "/my-reports", "/notifications", "/messages"
    }, produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<Resource> index() {
        Resource document = new ClassPathResource("static/index.html");
        if (!document.exists()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore()).build();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noCache())
                .contentType(MediaType.TEXT_HTML).body(document);
    }
}
