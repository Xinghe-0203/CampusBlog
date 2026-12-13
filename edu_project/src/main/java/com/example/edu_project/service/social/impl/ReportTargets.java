package com.example.edu_project.service.social.impl;

import com.example.edu_project.common.enums.PostStatus;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.BlogComment;
import com.example.edu_project.entity.BlogPost;
import com.example.edu_project.entity.BlogReport;
import com.example.edu_project.mapper.BlogPostMapper;
import com.example.edu_project.mapper.BlogReportMapper;
import com.example.edu_project.mapper.SocialPostMapper;
import com.example.edu_project.service.auth.SysUserService;
import com.example.edu_project.service.circle.CircleService;
import com.example.edu_project.service.circle.impl.CircleReportTarget;
import com.example.edu_project.service.post.BlogPostService;
import com.example.edu_project.service.social.BlogCommentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Objects;

/** ID 只在目标类型内有意义。校验和核实必须针对同一类资源，禁止回退到文章。 */
@Component
@RequiredArgsConstructor
class ReportTargets {
    enum Kind {
        ARTICLE("post", "文章"), CIRCLE_POST("circle_post", "动态"),
        COMMENT("comment", "评论"), USER("user", "账号");

        final String key;
        final String label;

        Kind(String key, String label) {
            this.key = key;
            this.label = label;
        }

        static Kind from(String key) {
            for (Kind target : values()) {
                if (target.key.equals(key)) return target;
            }
            throw new BusinessException(400, "无效的举报目标类型");
        }
    }

    private final BlogPostMapper articles;
    private final SocialPostMapper articleLocks;
    private final BlogReportMapper reports;
    private final CircleReportTarget circleTarget;
    private final CircleService circles;
    private final BlogPostService posts;
    private final BlogCommentService comments;
    private final SysUserService accounts;

    /** 首次快照前锁定目标，串行化同一目标的重复检查与提交。 */
    Long readableAuthor(Kind kind, Long id, Long reporterId) {
        Long author = switch (kind) {
            case CIRCLE_POST -> circleTarget.readableAuthor(id, reporterId);
            case ARTICLE -> {
                articles.lockForChange(id);
                yield publishedArticle(id).getUserId();
            }
            case COMMENT -> {
                articleLocks.lockForComment(id);
                BlogComment comment = comments.getById(id);
                if (comment == null) throw notFound();
                publishedArticle(comment.getPostId());
                yield comment.getUserId();
            }
            case USER -> {
                reports.lockReportedUser(id);
                yield accounts.getById(id) == null ? null : id;
            }
        };
        if (author == null) throw notFound();
        return author;
    }

    private BlogPost publishedArticle(Long id) {
        BlogPost post = articles.selectById(id);
        if (post == null || !Objects.equals(post.getStatus(), PostStatus.PUBLISHED.getValue())) {
            throw notFound();
        }
        return post;
    }

    private BusinessException notFound() {
        return new BusinessException(404, "举报目标不存在");
    }

    /** 仅在管理员核实后调用。拒绝过期或不匹配的目标，不自行修改计数或重写整个账号。 */
    Kind resolve(BlogReport report, Long handlerId) {
        Kind kind = Kind.from(report.getTargetType());
        Long id = report.getTargetId();
        Long author = readableAuthor(kind, id, report.getReporterId());
        if (!Objects.equals(author, report.getReportedUserId())) {
            throw new BusinessException(409, "举报目标已变化，请重新核对");
        }
        switch (kind) {
            case ARTICLE -> posts.adminDeletePost(id, handlerId);
            case CIRCLE_POST -> circles.deletePost(id, handlerId);
            case COMMENT -> comments.adminDeleteComment(id, handlerId);
            case USER -> accounts.banUser(id, true);
        }
        return kind;
    }
}
