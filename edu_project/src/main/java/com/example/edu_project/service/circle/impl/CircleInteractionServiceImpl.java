package com.example.edu_project.service.circle.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.edu_project.common.enums.BooleanStatus;
import com.example.edu_project.common.enums.IsDeleted;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.*;
import com.example.edu_project.mapper.*;
import com.example.edu_project.service.circle.CircleInteractionService;
import com.example.edu_project.service.social.NotificationService;
import com.example.edu_project.utils.HtmlSanitizer;
import com.example.edu_project.utils.TimeUtils;
import com.example.edu_project.utils.UserConverter;
import com.example.edu_project.vo.circle.CircleCommentVO;
import com.example.edu_project.vo.circle.CircleLikeResultVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 校友圈交互服务实现 — 负责点赞、评论、转发
 */
@Service
@RequiredArgsConstructor
public class CircleInteractionServiceImpl implements CircleInteractionService {

    private final CirclePostMapper circlePostMapper;
    private final CircleLikeMapper circleLikeMapper;
    private final CircleCommentMapper circleCommentMapper;
    private final CircleRepostMapper circleRepostMapper;
    private final SysUserMapper sysUserMapper;
    private final HtmlSanitizer htmlSanitizer;
    private final NotificationService notificationService;
    private final CircleVisibility visibility;

    // ==================== 点赞相关方法 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CircleLikeResultVO toggleLike(Long postId, Long userId) {
        circlePostMapper.lockPost(postId);
        CirclePost post = requireVisiblePost(postId, userId);
        CircleLikeResultVO result = new CircleLikeResultVO();
        CircleLike existing = circleLikeMapper.selectOne(new LambdaQueryWrapper<CircleLike>()
                .eq(CircleLike::getUserId, userId).eq(CircleLike::getPostId, postId));
        if (existing != null) {
            circleLikeMapper.logicalDeleteById(existing.getId());
            circlePostMapper.decrementLikeCount(postId);
            result.setAction("unlike");
        } else {
            // 唯一键包括已软删除的记录。再次点赞必须恢复旧行，不能重试重复插入。
            if (circleLikeMapper.restore(userId, postId) == 0) {
                CircleLike like = new CircleLike();
                like.setUserId(userId);
                like.setPostId(postId);
                circleLikeMapper.insert(like);
            }
            circlePostMapper.incrementLikeCount(postId);
            result.setAction("like");
            notificationService.sendNotification("LIKE", "有人赞了你的动态", "用户赞了你的动态",
                    userId, post.getUserId(), "CIRCLE_POST", postId);
        }
        CirclePost updatedPost = circlePostMapper.selectById(postId);
        result.setLikeCount(updatedPost != null ? updatedPost.getLikeCount() : 0);
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public Boolean checkLikeStatus(Long postId, Long userId) {
        if (userId == null) {
            return false;
        }
        LambdaQueryWrapper<CircleLike> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(CircleLike::getUserId, userId)
               .eq(CircleLike::getPostId, postId)
               .eq(CircleLike::getIsDeleted, 0);
        return circleLikeMapper.selectCount(wrapper) > 0;
    }

    // ==================== 评论相关方法 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createComment(Long postId, String content, Long parentId, Long replyToUserId, Long userId) {
        circlePostMapper.lockPost(postId);
        CirclePost post = requireVisiblePost(postId, userId);

        if (post.getAllowComment() != null && post.getAllowComment() == BooleanStatus.DISABLE.getValue()) {
            throw new BusinessException(403, "该动态禁止评论");
        }

        if (content == null || content.trim().isEmpty()) {
            throw new BusinessException(400, "评论内容不能为空");
        }
        if (content.length() > 500) {
            throw new BusinessException(400, "评论内容不能超过500字符");
        }

        if (parentId == null && replyToUserId != null) {
            throw new BusinessException(400, "回复必须指定父评论");
        }
        if (parentId != null) {
            CircleComment parentComment = circleCommentMapper.selectById(parentId);
            if (parentComment == null || parentComment.getIsDeleted() == IsDeleted.DELETED.getValue()) {
                throw new BusinessException(404, "父评论不存在");
            }
            if (!Objects.equals(parentComment.getPostId(), postId)) {
                throw new BusinessException(400, "父评论不属于该动态");
            }
            // 客户端将楼中楼展示为两层，回复对象可以是楼主或同楼的评论者。
            if (replyToUserId == null) replyToUserId = parentComment.getUserId();
            if (!Objects.equals(replyToUserId, parentComment.getUserId())
                    && !circleCommentMapper.exists(new LambdaQueryWrapper<CircleComment>()
                    .eq(CircleComment::getPostId, postId)
                    .eq(CircleComment::getParentId, parentId)
                    .eq(CircleComment::getUserId, replyToUserId))) {
                throw new BusinessException(400, "回复对象不属于该讨论");
            }
        }

        String sanitizedContent = htmlSanitizer.sanitizePlainText(content);
        if (sanitizedContent == null || sanitizedContent.isBlank()) {
            throw new BusinessException(400, "评论内容不能为空");
        }

        CircleComment comment = new CircleComment();
        comment.setPostId(postId);
        comment.setUserId(userId);
        comment.setContent(sanitizedContent);
        comment.setParentId(parentId);
        comment.setReplyToUserId(replyToUserId);
        comment.setLikeCount(0);

        circleCommentMapper.insert(comment);

        circlePostMapper.incrementCommentCount(postId);

        Long recipient = parentId == null ? post.getUserId() : replyToUserId;
        if (recipient != null && !recipient.equals(userId) && visibility.mayRead(post, recipient)) {
            boolean reply = parentId != null;
            notificationService.sendNotification(reply ? "REPLY" : "COMMENT",
                    reply ? "有人回复了你的评论" : "有人评论了你的动态",
                    reply ? "用户回复了你的评论" : "用户评论了你的动态",
                    userId, recipient, "CIRCLE_POST", postId);
        }
        return comment.getId();
    }

    @Override
    @Transactional(readOnly = true)
    public List<CircleCommentVO> getComments(Long postId, Long currentUserId) {
        requireVisiblePost(postId, currentUserId);

        LambdaQueryWrapper<CircleComment> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(CircleComment::getPostId, postId)
               .eq(CircleComment::getIsDeleted, 0)
               .orderByAsc(CircleComment::getCreateTime, CircleComment::getId);
        List<CircleComment> comments = circleCommentMapper.selectList(wrapper);

        if (comments.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> participants = new LinkedHashSet<>();
        comments.forEach(comment -> {
            participants.add(comment.getUserId());
            if (comment.getReplyToUserId() != null) participants.add(comment.getReplyToUserId());
        });
        List<Long> ids = new ArrayList<>(participants);
        Map<Long, SysUser> userMap = new HashMap<>();
        for (int i = 0; i < ids.size(); i += 400) {
            sysUserMapper.selectBatchIds(ids.subList(i, Math.min(i + 400, ids.size())))
                    .forEach(user -> userMap.put(user.getId(), user));
        }

        List<CircleCommentVO> commentVOs = comments.stream()
                .map(comment -> convertToCommentVO(comment, userMap))
                .collect(Collectors.toList());

        Map<Long, CircleCommentVO> voMap = commentVOs.stream()
                .collect(Collectors.toMap(CircleCommentVO::getId, c -> c));

        List<CircleCommentVO> rootComments = new ArrayList<>();
        for (CircleCommentVO vo : commentVOs) {
            if (vo.getParentId() == null) {
                rootComments.add(vo);
            } else {
                CircleCommentVO parent = voMap.get(vo.getParentId());
                if (parent != null) {
                    if (parent.getReplies() == null) {
                        parent.setReplies(new ArrayList<>());
                    }
                    parent.getReplies().add(vo);
                }
            }
        }

        return rootComments;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteComment(Long commentId, Long userId) {
        circlePostMapper.lockForComment(commentId);
        CircleComment comment = circleCommentMapper.selectById(commentId);
        if (comment == null || comment.getIsDeleted() == IsDeleted.DELETED.getValue()) {
            throw new BusinessException(404, "评论不存在");
        }

        if (!Objects.equals(userId, comment.getUserId()) && !com.example.edu_project.utils.SecurityUtils.isCurrentUserAdmin()) {
            throw new BusinessException(403, "无权删除此评论");
        }

        List<Long> ids = descendantIds(comment.getPostId(), commentId);
        int removed = 0;
        for (int start = 0; start < ids.size(); start += 400) {
            removed += circleCommentMapper.deleteByIds(ids.subList(start, Math.min(start + 400, ids.size())));
        }
        if (removed > 0) circlePostMapper.decrementCommentCount(comment.getPostId(), removed);
    }

    // ==================== 转发相关方法 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long repostPost(Long originalPostId, String content, Long userId) {
        if (content != null && content.length() > 2000) {
            throw new BusinessException(400, "动态内容不能超过2000字符");
        }
        circlePostMapper.lockPost(originalPostId);
        CirclePost originalPost = circlePostMapper.selectById(originalPostId);
        if (originalPost == null || originalPost.getStatus() != 1) {
            throw new BusinessException(404, "原动态不存在");
        }

        if (originalPost.getAllowRepost() != null && originalPost.getAllowRepost() == BooleanStatus.DISABLE.getValue()) {
            throw new BusinessException(403, "该动态禁止转发");
        }

        if (!visibility.mayRead(originalPost, userId)) {
            throw new BusinessException(403, "无权转发此动态");
        }

        String sanitizedContent = content != null ? htmlSanitizer.sanitizePlainText(content) : null;

        CirclePost newPost = new CirclePost();
        newPost.setUserId(userId);
        newPost.setContent(sanitizedContent != null ? sanitizedContent : "");
        newPost.setContentType(3);
        newPost.setRepostId(originalPostId);
        newPost.setRepostUserId(originalPost.getUserId());
        newPost.setLikeCount(0);
        newPost.setCommentCount(0);
        newPost.setRepostCount(0);
        newPost.setViewCount(0L);
        newPost.setIsTop(0);
        newPost.setStatus(1);
        newPost.setVisibility(Objects.requireNonNullElse(originalPost.getVisibility(), 0));
        newPost.setAllowComment(originalPost.getAllowComment());
        newPost.setAllowRepost(originalPost.getAllowRepost());

        circlePostMapper.insert(newPost);

        CircleRepost repost = new CircleRepost();
        repost.setUserId(userId);
        repost.setOriginalPostId(originalPostId);
        repost.setNewPostId(newPost.getId());
        circleRepostMapper.insert(repost);

        circlePostMapper.incrementRepostCount(originalPostId);

        Long originalAuthorId = originalPost.getUserId();
        if (originalAuthorId != null && !originalAuthorId.equals(userId)) {
            notificationService.sendNotification(
                    "REPOST",
                    "有人转发了你的动态",
                    "用户转发了你的动态",
                    userId,
                    originalAuthorId,
                    "CIRCLE_POST",
                    originalPostId
            );
        }

        return newPost.getId();
    }

    @Override
    @Transactional(readOnly = true)
    public Boolean checkRepostStatus(Long postId, Long userId) {
        if (userId == null) {
            return false;
        }
        LambdaQueryWrapper<CircleRepost> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(CircleRepost::getUserId, userId)
               .eq(CircleRepost::getOriginalPostId, postId)
               .eq(CircleRepost::getIsDeleted, 0);
        return circleRepostMapper.selectCount(wrapper) > 0;
    }

    // ==================== 私有辅助方法 ====================

    private CirclePost requireVisiblePost(Long postId, Long viewer) {
        CirclePost post = circlePostMapper.selectById(postId);
        if (post == null || !Objects.equals(post.getStatus(), 1)) {
            throw new BusinessException(404, "动态不存在");
        }
        if (!visibility.mayRead(post, viewer)) throw new BusinessException(403, "无权访问此动态");
        return post;
    }

    private List<Long> descendantIds(Long postId, Long rootId) {
        List<CircleComment> replies = circleCommentMapper.selectList(new LambdaQueryWrapper<CircleComment>()
                .select(CircleComment::getId, CircleComment::getParentId)
                .eq(CircleComment::getPostId, postId).isNotNull(CircleComment::getParentId));
        Map<Long, List<Long>> children = new HashMap<>();
        for (CircleComment reply : replies) {
            children.computeIfAbsent(reply.getParentId(), ignored -> new ArrayList<>()).add(reply.getId());
        }
        // 迭代遍历，无需递归深度上限，保留同一动态其他根评论。
        Set<Long> visited = new LinkedHashSet<>();
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(rootId);
        while (!queue.isEmpty()) {
            Long id = queue.removeFirst();
            if (visited.add(id)) queue.addAll(children.getOrDefault(id, List.of()));
        }
        return new ArrayList<>(visited);
    }

    private CircleCommentVO convertToCommentVO(CircleComment comment, Map<Long, SysUser> userMap) {
        CircleCommentVO vo = new CircleCommentVO();
        vo.setId(comment.getId());
        vo.setPostId(comment.getPostId());
        vo.setContent(comment.getContent());
        vo.setParentId(comment.getParentId());
        vo.setReplyToUserId(comment.getReplyToUserId());
        vo.setLikeCount(comment.getLikeCount());
        vo.setCreateTime(comment.getCreateTime());
        vo.setTimeAgo(TimeUtils.getTimeAgo(comment.getCreateTime()));
        vo.setReplies(new ArrayList<>());

        SysUser user = userMap.get(comment.getUserId());
        if (user != null) {
            vo.setUser(UserConverter.toUserVO(user));
        }

        if (comment.getReplyToUserId() != null) {
            SysUser replyUser = userMap.get(comment.getReplyToUserId());
            if (replyUser != null) {
                vo.setReplyToNickname(replyUser.getNickname());
            }
        }

        return vo;
    }
}
