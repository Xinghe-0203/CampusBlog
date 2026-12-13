package com.example.edu_project.event;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

/**
 * 评论创建事件，用于在事务提交后异步发送通知
 */
@Getter
public class CommentCreatedEvent extends ApplicationEvent {
    private final Long commentId;
    private final Long commenterUserId;  // 评论者用户ID
    private final Long recipientUserId; // 根评论通知文章作者，回复通知直接父评论作者
    private final Long postId;
    private final String content;
    private final boolean isReply;  // 是否是回复

    public CommentCreatedEvent(Long commentId, Long commenterUserId, Long recipientUserId,
                               Long postId, String content, boolean isReply) {
        super(commentId);
        this.commentId = commentId;
        this.commenterUserId = commenterUserId;
        this.recipientUserId = recipientUserId;
        this.postId = postId;
        this.content = content;
        this.isReply = isReply;
    }
}
