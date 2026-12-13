package com.example.edu_project.service.circle.impl;

import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.CirclePost;
import com.example.edu_project.mapper.CirclePostMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Objects;

/** 举报入口与详情使用同一可见性规则，但不触发详情页的阅读计数。 */
@Component
@RequiredArgsConstructor
public class CircleReportTarget {
    private final CirclePostMapper posts;
    private final CircleVisibility visibility;

    /** 在举报写事务中使用，与编辑、互动、删除沿用同一把动态行锁。 */
    public Long readableAuthor(Long id, Long reporterId) {
        posts.lockPost(id);
        CirclePost post = posts.selectById(id);
        if (post == null || !Objects.equals(post.getStatus(), 1)) {
            throw new BusinessException(404, "动态不存在");
        }
        if (!visibility.mayRead(post, reporterId)) {
            throw new BusinessException(403, "无权查看此动态");
        }
        return post.getUserId();
    }
}
