package com.example.edu_project.service.circle.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.edu_project.common.enums.Visibility;
import com.example.edu_project.entity.CirclePost;
import com.example.edu_project.service.social.FollowService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Objects;

/** 统一列表、原动态、详情与互动入口的可见性。过滤发生在分页之前。 */
@Component
@RequiredArgsConstructor
public class CircleVisibility {
    private final FollowService followService;

    // 通过关注表的唯一键查询，不在 Java 中加载整个关注列表或拼装 IN 参数。
    private static final String FOLLOWS = """
            EXISTS (SELECT 1 FROM blog_follow f
                    WHERE f.follower_id = {0} AND f.following_id = blog_circle_post.user_id
                      AND f.is_deleted = 0)
            """;

    boolean mayRead(CirclePost post, Long viewer) {
        if (post == null || !Objects.equals(post.getStatus(), 1)) return false;
        if (post.getVisibility() == null || post.getVisibility() == Visibility.PUBLIC.getValue()) return true;
        if (viewer == null) return false;
        if (viewer.equals(post.getUserId())) return true;
        return post.getVisibility() == Visibility.FOLLOWERS.getValue()
                && followService.isFollowing(post.getUserId(), viewer);
    }

    public LambdaQueryWrapper<CirclePost> visibleTo(Long viewer) {
        return new LambdaQueryWrapper<CirclePost>().eq(CirclePost::getStatus, 1)
                .and(w -> {
                    w.eq(CirclePost::getVisibility, Visibility.PUBLIC.getValue())
                            .or().isNull(CirclePost::getVisibility);
                    if (viewer != null) {
                        w.or().eq(CirclePost::getUserId, viewer)
                                .or(f -> f.eq(CirclePost::getVisibility, Visibility.FOLLOWERS.getValue())
                                        .apply(FOLLOWS, viewer));
                    }
                });
    }

    LambdaQueryWrapper<CirclePost> following(Long viewer) {
        return new LambdaQueryWrapper<CirclePost>().eq(CirclePost::getStatus, 1)
                .in(CirclePost::getVisibility, Visibility.PUBLIC.getValue(), Visibility.FOLLOWERS.getValue())
                .apply(FOLLOWS, viewer)
                .apply("EXISTS (SELECT 1 FROM sys_user u WHERE u.id = blog_circle_post.user_id "
                        + "AND u.status = 1 AND u.is_deleted = 0)");
    }
}
