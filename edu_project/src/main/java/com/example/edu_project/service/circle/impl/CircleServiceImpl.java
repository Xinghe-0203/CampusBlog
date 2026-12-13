package com.example.edu_project.service.circle.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.edu_project.common.enums.BooleanStatus;
import com.example.edu_project.common.enums.PostStatus;
import com.example.edu_project.common.enums.Visibility;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.CirclePost;
import com.example.edu_project.entity.CircleRepost;
import com.example.edu_project.entity.SysUser;
import com.example.edu_project.entity.Topic;
import com.example.edu_project.mapper.CirclePostMapper;
import com.example.edu_project.mapper.CircleRepostMapper;
import com.example.edu_project.mapper.SysUserMapper;
import com.example.edu_project.mapper.TopicMapper;
import com.example.edu_project.service.circle.CircleInteractionService;
import com.example.edu_project.service.circle.CircleQueryService;
import com.example.edu_project.service.circle.CircleService;
import com.example.edu_project.service.content.TopicService;
import com.example.edu_project.service.social.NotificationService;
import com.example.edu_project.utils.HtmlSanitizer;
import com.example.edu_project.vo.circle.CircleCommentVO;
import com.example.edu_project.vo.circle.CircleLikeResultVO;
import com.example.edu_project.dto.circle.CircleFeedQuery;
import com.example.edu_project.vo.circle.CirclePostVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 校友圈服务实现类 — 负责核心 CRUD 和帖子管理
 * 查询和交互方法已委托给 CircleQueryService 和 CircleInteractionService
 */
@Service
@RequiredArgsConstructor
public class CircleServiceImpl extends ServiceImpl<CirclePostMapper, CirclePost> implements CircleService {

    private final SysUserMapper sysUserMapper;
    private final CircleVisibility access;
    private final CircleRepostMapper repostMapper;
    private final HtmlSanitizer htmlSanitizer;
    private final NotificationService notificationService;
    private final TopicService topicService;
    private final TopicMapper topicMapper;
    private final CircleQueryService circleQueryService;
    private final CircleInteractionService circleInteractionService;

    // ==================== 核心 CRUD ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createPost(String content, List<String> images, List<String> videos, String location, Long repostId,
                           Long userId,
                           Integer visibility, Integer allowComment, Integer allowRepost,
                           List<Long> explicitTopicIds) {
        String sanitizedContent = content != null ? htmlSanitizer.sanitizePlainText(content) : null;
        if (StrUtil.isBlank(sanitizedContent) && (images == null || images.isEmpty()) && (videos == null || videos.isEmpty()) && repostId == null) {
            throw new BusinessException(400, "动态内容不能为空");
        }
        if (content != null && content.length() > 2000) {
            throw new BusinessException(400, "动态内容不能超过2000字符");
        }
        if (location != null && location.length() > 100) {
            throw new BusinessException(400, "位置信息不能超过100字符");
        }

        Integer contentType = 1;
        CirclePost originalPost = null;
        if (repostId != null) {
            baseMapper.lockPost(repostId);
            originalPost = this.getById(repostId);
            if (originalPost == null) {
                throw new BusinessException(404, "原动态不存在");
            }
            if (originalPost.getAllowRepost() != null && originalPost.getAllowRepost() == BooleanStatus.DISABLE.getValue()) {
                throw new BusinessException(403, "该动态禁止转发");
            }
            if (!access.mayRead(originalPost, userId)) {
                throw new BusinessException(403, "无权转发此动态");
            }
            visibility = Math.max(Objects.requireNonNullElse(visibility, 0),
                    Objects.requireNonNullElse(originalPost.getVisibility(), 0));
            contentType = 3;
        } else if (videos != null && !videos.isEmpty()) {
            contentType = 4;
        } else if (images != null && !images.isEmpty()) {
            contentType = 2;
        }

        List<SysUser> mentionedUsers = new ArrayList<>();
        if (sanitizedContent != null) {
            mentionedUsers = parseMentions(sanitizedContent, userId);
        }

        Set<Long> linkedTopics = new LinkedHashSet<>();
        if (sanitizedContent != null) linkedTopics.addAll(parseAndGetTopicIds(sanitizedContent));
        if (explicitTopicIds != null) linkedTopics.addAll(explicitTopicIds);
        List<Long> topicIds = publishedTopics(linkedTopics);

        CirclePost post = new CirclePost();
        post.setUserId(userId);
        post.setContent(Objects.requireNonNullElse(sanitizedContent, ""));
        if (originalPost != null) post.setRepostUserId(originalPost.getUserId());
        post.setContentType(contentType);
        post.setLocation(location != null ? htmlSanitizer.sanitizePlainText(location) : null);
        post.setRepostId(repostId);
        post.setViewCount(0L);
        post.setLikeCount(0);
        post.setCommentCount(0);
        post.setRepostCount(0);
        post.setIsTop(0);
        post.setStatus(1);
        post.setVisibility(visibility != null ? visibility : Visibility.PUBLIC.getValue());
        post.setAllowComment(allowComment != null ? allowComment : BooleanStatus.ENABLE.getValue());
        post.setAllowRepost(allowRepost != null ? allowRepost : BooleanStatus.ENABLE.getValue());

        if (images != null && !images.isEmpty()) {
            post.setImageUrls(cn.hutool.json.JSONUtil.toJsonStr(images));
        }

        if (videos != null && !videos.isEmpty()) {
            post.setVideoUrls(cn.hutool.json.JSONUtil.toJsonStr(videos));
        }

        if (!mentionedUsers.isEmpty()) {
            List<Long> mentionedUserIds = mentionedUsers.stream().map(SysUser::getId).collect(Collectors.toList());
            post.setMentions(cn.hutool.json.JSONUtil.toJsonStr(mentionedUserIds));
        }

        if (!topicIds.isEmpty()) {
            post.setTopicIds(topicIds);
        }

        this.save(post);
        // 数量、转发关系及站内通知同动态原子提交；回滚时不产生孤立记录。
        topicIds.forEach(topicMapper::incrementPostCount);
        if (originalPost != null) {
            CircleRepost repost = new CircleRepost();
            repost.setUserId(userId);
            repost.setOriginalPostId(repostId);
            repost.setNewPostId(post.getId());
            repostMapper.insert(repost);
            baseMapper.incrementRepostCount(repostId);
            notificationService.sendNotification("REPOST", "有人转发了你的动态", "用户转发了你的动态",
                    userId, originalPost.getUserId(), "CIRCLE_POST", repostId);
        }
        for (SysUser mentionedUser : mentionedUsers) {
            if (access.mayRead(post, mentionedUser.getId())) {
                notificationService.sendNotification("MENTION", "有人在动态中@了你", "用户在动态中提及了你",
                        userId, mentionedUser.getId(), "CIRCLE_POST", post.getId());
            }
        }

        return post.getId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updatePost(Long postId, String content, List<String> images, List<String> videos,
                           String location, List<Long> topicIds,
                           Integer visibility, Integer allowComment, Integer allowRepost,
                           Long userId) {
        baseMapper.lockPost(postId);
        CirclePost post = this.getById(postId);
        if (post == null || post.getStatus() != 1) {
            throw new BusinessException(404, "动态不存在");
        }
        if (!Objects.equals(userId, post.getUserId())) {
            throw new BusinessException(403, "无权编辑此动态");
        }

        // 只回写编辑字段，不回写审核状态、点赞数或阅读数。
        CirclePost patch = new CirclePost();
        patch.setId(postId);
        if (content != null) {
            if (content.length() > 2000) throw new BusinessException(400, "动态内容不能超过2000字符");
            patch.setContent(htmlSanitizer.sanitizePlainText(content));
        }
        if (images != null) patch.setImageUrls(cn.hutool.json.JSONUtil.toJsonStr(images));
        if (videos != null) patch.setVideoUrls(cn.hutool.json.JSONUtil.toJsonStr(videos));
        boolean hasVideo = videos == null ? hasMedia(post.getVideoUrls()) : !videos.isEmpty();
        boolean hasImage = images == null ? hasMedia(post.getImageUrls()) : !images.isEmpty();
        if (post.getRepostId() == null && !hasImage && !hasVideo
                && StrUtil.isBlank(content == null ? post.getContent() : patch.getContent())) {
            throw new BusinessException(400, "动态内容不能为空");
        }
        patch.setContentType(post.getRepostId() != null ? 3 : hasVideo ? 4 : hasImage ? 2 : 1);
        if (location != null) patch.setLocation(htmlSanitizer.sanitizePlainText(location));
        if (topicIds != null) {
            List<Long> normalized = publishedTopics(topicIds);
            Set<Long> previous = new HashSet<>(Objects.requireNonNullElse(post.getTopicIds(), List.of()));
            patch.setTopicIds(normalized);
            previous.stream().filter(id -> !normalized.contains(id)).forEach(topicMapper::decrementPostCount);
            normalized.stream().filter(id -> !previous.contains(id)).forEach(topicMapper::incrementPostCount);
        }
        patch.setVisibility(visibility);
        patch.setAllowComment(allowComment);
        patch.setAllowRepost(allowRepost);
        this.updateById(patch);
    }

    private static boolean hasMedia(String encoded) {
        return StrUtil.isNotBlank(encoded) && !cn.hutool.json.JSONUtil.parseArray(encoded).isEmpty();
    }

    private List<Long> publishedTopics(Collection<Long> ids) {
        List<Long> requested = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (requested.isEmpty()) return List.of();
        if (requested.size() > 100) throw new BusinessException(400, "话题数量不能超过100");
        Set<Long> active = topicService.listByIds(requested).stream()
                .filter(t -> Objects.equals(t.getStatus(), PostStatus.PUBLISHED.getValue()))
                .map(Topic::getId).collect(Collectors.toSet());
        return requested.stream().filter(active::contains).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deletePost(Long postId, Long userId) {
        baseMapper.lockPost(postId);
        CirclePost post = this.getById(postId);
        if (post == null) {
            throw new BusinessException(404, "动态不存在");
        }
        if (!Objects.equals(userId, post.getUserId()) && !com.example.edu_project.utils.SecurityUtils.isCurrentUserAdmin()) {
            throw new BusinessException(403, "无权删除此动态");
        }

        if (post.getRepostId() != null) {
            repostMapper.delete(new LambdaQueryWrapper<CircleRepost>()
                    .eq(CircleRepost::getNewPostId, postId));
            baseMapper.decrementRepostCount(post.getRepostId());
        }

        if (Objects.equals(post.getStatus(), 1) && post.getTopicIds() != null && !post.getTopicIds().isEmpty()) {
            for (Long tid : new LinkedHashSet<>(post.getTopicIds())) {
                topicMapper.decrementPostCount(tid);
            }
        }

        this.removeById(postId);
    }

    // ==================== 私有辅助方法 ====================

    private List<SysUser> parseMentions(String content, Long authorId) {
        List<SysUser> mentionedUsers = new ArrayList<>();
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("@([\\w\\u4e00-\\u9fa5]{1,20})");
        java.util.regex.Matcher matcher = pattern.matcher(content);
        Set<String> mentionedUsernames = new HashSet<>();

        while (matcher.find()) {
            mentionedUsernames.add(matcher.group(1));
        }

        if (!mentionedUsernames.isEmpty()) {
            LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<>();
            wrapper.and(w -> w.in(SysUser::getUsername, mentionedUsernames)
                              .or().in(SysUser::getNickname, mentionedUsernames));
            List<SysUser> foundUsers = sysUserMapper.selectList(wrapper);
            for (SysUser user : foundUsers) {
                if (!user.getId().equals(authorId)) {
                    mentionedUsers.add(user);
                }
            }
        }

        return mentionedUsers;
    }

    private List<Long> parseAndGetTopicIds(String content) {
        List<Long> topicIds = new ArrayList<>();
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("#([\\w\\u4e00-\\u9fa5]{1,30})");
        java.util.regex.Matcher matcher = pattern.matcher(content);
        Set<String> topicNames = new HashSet<>();

        while (matcher.find()) {
            String topicName = matcher.group(1);
            if (!topicName.isEmpty()) {
                topicNames.add(topicName);
            }
        }

        for (String topicName : topicNames) {
            Long topicId = topicService.getOrCreateTopic(topicName);
            if (topicId != null) {
                topicIds.add(topicId);
            }
        }

        return topicIds;
    }

    @Override
    @Transactional(readOnly = true)
    public List<CirclePostVO> getRecommendFeed(CircleFeedQuery filter, Long currentUserId) {
        return circleQueryService.getRecommendFeed(filter, currentUserId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CirclePostVO> getFollowingFeed(int page, int pageSize, Long userId) {
        return circleQueryService.getFollowingFeed(page, pageSize, userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CirclePostVO getPostDetail(Long postId, Long currentUserId) {
        return circleQueryService.getPostDetail(postId, currentUserId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CirclePostVO> searchPosts(String keyword, int page, int pageSize, Long currentUserId) {
        return circleQueryService.searchPosts(keyword, page, pageSize, currentUserId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CirclePostVO> getPostsByTopic(Long topicId, int page, int pageSize, Long currentUserId) {
        return circleQueryService.getPostsByTopic(topicId, page, pageSize, currentUserId);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<CirclePostVO> getUserPosts(Long targetUserId, int page, int pageSize, Long currentUserId) {
        return circleQueryService.getUserPosts(targetUserId, page, pageSize, currentUserId);
    }

    // ==================== 委托方法 — 交互 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CircleLikeResultVO toggleLike(Long postId, Long userId) {
        return circleInteractionService.toggleLike(postId, userId);
    }

    @Override
    @Transactional(readOnly = true)
    public Boolean checkLikeStatus(Long postId, Long userId) {
        return circleInteractionService.checkLikeStatus(postId, userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createComment(Long postId, String content, Long parentId, Long replyToUserId, Long userId) {
        return circleInteractionService.createComment(postId, content, parentId, replyToUserId, userId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CircleCommentVO> getComments(Long postId, Long currentUserId) {
        return circleInteractionService.getComments(postId, currentUserId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteComment(Long commentId, Long userId) {
        circleInteractionService.deleteComment(commentId, userId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long repostPost(Long originalPostId, String content, Long userId) {
        return circleInteractionService.repostPost(originalPostId, content, userId);
    }

    @Override
    @Transactional(readOnly = true)
    public Boolean checkRepostStatus(Long postId, Long userId) {
        return circleInteractionService.checkRepostStatus(postId, userId);
    }
}
