package com.example.edu_project.config.web;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

import static java.util.Map.entry;

/**
 * 限流配置属性类
 * 集中管理接口限流阈值配置
 */
@Data
@ConfigurationProperties(prefix = "rate-limit")
public class RateLimitProperties {

    /**
     * 登录接口限流（次/分钟）
     */
    private int login = 10;

    /**
     * 注册接口限流（次/分钟）
     */
    private int register = 5;

    /**
     * 发送验证码接口限流（次/分钟）
     */
    private int sendCode = 3;

    /**
     * 重置密码接口限流（次/分钟）
     */
    private int resetPassword = 5;

    /**
     * 用户搜索接口限流（次/分钟）
     */
    private int userSearch = 20;

    /**
     * 媒体上传接口限流（次/分钟）
     */
    private int mediaUpload = 10;

    /**
     * 校友圈发帖限流（次/分钟）
     */
    private int circlePost = 10;

    /**
     * 用户通用接口限流（次/分钟）
     */
    private int userGeneral = 30;

    /**
     * 文章通用接口限流（次/分钟）
     */
    private int postGeneral = 10;

    /**
     * 评论接口限流（次/分钟）
     */
    private int comment = 20;

    /**
     * 点赞接口限流（次/分钟）
     */
    private int like = 30;

    /**
     * 收藏接口限流（次/分钟）
     */
    private int collect = 30;

    /**
     * 校友圈通用限流（次/分钟）
     */
    private int circleGeneral = 10;

    /**
     * 媒体通用限流（次/分钟）
     */
    private int mediaGeneral = 10;

    /**
     * 分享接口限流（次/分钟）
     */
    private int share = 20;

    /**
     * 私信接口限流（次/分钟）
     */
    private int message = 20;

    /**
     * 认证接口限流（次/分钟）
     */
    private int auth = 20;

    /**
     * 标签接口限流（次/分钟）
     */
    private int tag = 30;

    /**
     * 话题接口限流（次/分钟）
     */
    private int topic = 30;

    /**
     * 关注接口限流（次/分钟）
     */
    private int follow = 20;

    /**
     * 趋势接口限流（次/分钟）
     */
    private int trending = 20;

    /**
     * 通知接口限流（次/分钟）
     */
    private int notification = 30;

    /**
     * 举报接口限流（次/分钟）
     */
    private int report = 10;

    /**
     * 统计接口限流（次/分钟）
     */
    private int statistics = 20;

    /** 校园墙翻页、搜索、收藏列表和批量状态查询。详情会写阅读数，不在此列。 */
    private int circleRead = 120;

    /** 文章列表、我的文章和搜索建议。 */
    private int postRead = 120;

    /** 相对于 MVC 接口前缀。精确端点优先于所属模块；根路径写操作同样受限。 */
    Map<String, Integer> routes() {
        return Map.ofEntries(
                entry("/user/login", login), entry("/user/register", register),
                entry("/auth/register/verify", Math.min(register, auth)),
                entry("/auth/register/send-code", sendCode), entry("/auth/password/send-code", sendCode),
                entry("/auth/password/reset-password", resetPassword), entry("/user/search", userSearch),
                entry("/media/upload", mediaUpload), entry("/media/upload/multiple", Math.min(mediaUpload, mediaGeneral)),
                entry("/circle/post", circlePost), entry("/user", userGeneral), entry("/post", postGeneral),
                entry("/comment", comment), entry("/like", like), entry("/collect", collect),
                entry("/circle", circleGeneral), entry("/media", mediaGeneral), entry("/share", share),
                entry("/message", message), entry("/auth", auth), entry("/tag", tag), entry("/topic", topic),
                entry("/follow", follow), entry("/trending", trending), entry("/notification", notification),
                entry("/report", report), entry("/statistics", statistics));
    }

    Map<String, Integer> feedReads() {
        return Map.ofEntries(
                entry("/circle/feed/recommend", circleRead), entry("/circle/feed/following", circleRead),
                entry("/circle/search", circleRead), entry("/circle/user/{userId}", circleRead),
                entry("/circle/bookmarks", circleRead), entry("/circle/bookmarks/status", circleRead),
                entry("/post/list", postRead), entry("/post/my", postRead),
                entry("/post/search/advanced", postRead), entry("/post/search/suggest", postRead));
    }
}
