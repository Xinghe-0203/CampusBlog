package com.example.edu_project.service.post.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.edu_project.common.enums.IsDeleted;
import com.example.edu_project.common.enums.PostStatus;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.config.cache.CaffeineCacheConfig;
import com.example.edu_project.dto.post.AdminPostQueryRequest;
import com.example.edu_project.dto.post.PostAdvancedSearchRequest;
import com.example.edu_project.dto.post.PostCreateRequest;
import com.example.edu_project.dto.post.PostQueryRequest;
import com.example.edu_project.dto.post.SaveDraftRequest;
import com.example.edu_project.entity.*;
import com.example.edu_project.mapper.*;
import com.example.edu_project.service.post.BlogPostService;
import com.example.edu_project.service.content.TrendingService;
import com.example.edu_project.service.post.BlogTagService;
import com.example.edu_project.service.post.PostInteractionService;
import com.example.edu_project.service.post.PostQueryService;
import com.example.edu_project.service.social.NotificationService;
import com.example.edu_project.utils.HtmlSanitizer;
import com.example.edu_project.utils.SecurityUtils;
import com.example.edu_project.vo.post.PostDetailResponse;
import com.example.edu_project.vo.post.PostListResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;

/**
 * 文章服务实现类 — 负责核心 CRUD（创建、更新、删除、审核）
 * 查询和交互方法已委托给 PostQueryService 和 PostInteractionService
 */
@Slf4j
@Service
public class BlogPostServiceImpl extends ServiceImpl<BlogPostMapper, BlogPost> implements BlogPostService {

    @Autowired
    private BlogPostTagMapper blogPostTagMapper;

    @Autowired
    private BlogTagMapper blogTagMapper;

    @Autowired
    private BlogCommentMapper blogCommentMapper;

    @Autowired
    private BlogLikeMapper blogLikeMapper;

    @Autowired
    private BlogCollectMapper blogCollectMapper;

    @Autowired
    private HtmlSanitizer htmlSanitizer;

    @Autowired
    private BlogDraftMapper blogDraftMapper;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private TrendingService trendingService;

    @Autowired
    private BlogTagService blogTagService;

    @Autowired
    private TopicMapper topicMapper;

    @Autowired
    private PostQueryService postQueryService;

    @Autowired
    private PostInteractionService postInteractionService;

    private void validatePostRequest(PostCreateRequest request) {
        if (request.getTitle() == null || request.getTitle().trim().isEmpty()) {
            throw new BusinessException(400, "文章标题不能为空");
        }
        if (request.getContent() == null || request.getContent().trim().isEmpty()) {
            throw new BusinessException(400, "文章内容不能为空");
        }
        if (request.getTitle().length() > 200) {
            throw new BusinessException(400, "文章标题不能超过200字符");
        }
        if (request.getContent() != null && request.getContent().length() > 300000) {
            throw new BusinessException(400, "文章内容不能超过30万字符");
        }
    }

    // ==================== 核心 CRUD ====================

    @Override
    @CacheEvict(value = {CaffeineCacheConfig.TRENDING_CACHE, CaffeineCacheConfig.STATS_CACHE, CaffeineCacheConfig.HOT_TAGS_CACHE}, allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public Long createPost(PostCreateRequest request, Long userId, boolean isAdmin) {
        validatePostRequest(request);

        BlogPost post = new BlogPost();
        post.setUserId(userId);
        post.setStatus(PostStatus.PUBLISHED.getValue());
        post.setViewCount(0L);
        post.setLikeCount(0);
        post.setCommentCount(0);
        post.setCollectCount(0);
        post.setShareCount(0);
        Set<Long> topics = prepareContent(post, request);
        List<Long> tags = resolveTagIds(request.getTagIds(), request.getTagNames());
        this.save(post);
        savePostTags(post.getId(), tags);
        updateTopics(Set.of(), topics);
        return post.getId();
    }

    private Set<Long> prepareContent(BlogPost post, PostCreateRequest request) {
        post.setTitle(htmlSanitizer.sanitizeRichText(request.getTitle()));
        post.setSummary(htmlSanitizer.sanitizeRichText(request.getSummary()));
        post.setContent(htmlSanitizer.sanitizeMarkdown(request.getContent()));
        if (request.getCategory() != null) post.setCategory(htmlSanitizer.sanitizePlainText(request.getCategory()));
        if (post.getCategory() == null) post.setCategory("默认分类");
        post.setCoverUrl(request.getCoverImage());
        if (post.getTitle().isBlank() || post.getTitle().length() > 200
                || (post.getSummary() != null && post.getSummary().length() > 500)
                || post.getCategory().length() > 50 || (post.getCoverUrl() != null && post.getCoverUrl().length() > 500)) {
            throw new BusinessException(400, "文章标题、摘要、分类或封面格式不正确");
        }
        Set<Long> topics = new LinkedHashSet<>();
        if (request.getTopicIds() != null) topics.addAll(request.getTopicIds());
        if (!topics.isEmpty() && (topics.contains(null) || topics.size() > 20
                || topicMapper.selectCount(new LambdaQueryWrapper<Topic>().in(Topic::getId, topics)
                .eq(Topic::getStatus, 1)) != topics.size())) {
            throw new BusinessException(400, "请选择有效的话题");
        }
        post.setTopicIds(topics.isEmpty() ? null : cn.hutool.json.JSONUtil.toJsonStr(topics));
        return topics;
    }

    private void updateTopics(Set<Long> before, Set<Long> after) {
        before.stream().filter(id -> !after.contains(id)).sorted().forEach(topicMapper::decrementPostCount);
        after.stream().filter(id -> !before.contains(id)).sorted().forEach(topicMapper::incrementPostCount);
    }

    private BlogPost requireLiveForChange(Long postId) {
        baseMapper.lockForChange(postId);
        BlogPost post = this.getById(postId);
        if (post == null || Objects.equals(post.getIsDeleted(), IsDeleted.DELETED.getValue())) {
            throw new BusinessException(404, "文章不存在");
        }
        return post;
    }

    @Override
    @CacheEvict(value = {CaffeineCacheConfig.TRENDING_CACHE, CaffeineCacheConfig.STATS_CACHE, CaffeineCacheConfig.HOT_TAGS_CACHE}, allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public Long createPost(PostCreateRequest request, Long userId) {
        return createPost(request, userId, false);
    }

    @Override
    @CacheEvict(value = {CaffeineCacheConfig.TRENDING_CACHE, CaffeineCacheConfig.STATS_CACHE, CaffeineCacheConfig.HOT_TAGS_CACHE}, allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public void updatePost(PostCreateRequest request, Long userId, boolean isAdmin) {
        if (request.getId() == null) {
            throw new BusinessException(400, "文章ID不能为空");
        }
        validatePostRequest(request);

        if (userId == null) {
            throw new BusinessException(401, "用户未登录");
        }

        BlogPost post = requireLiveForChange(request.getId());
        if (!Objects.equals(userId, post.getUserId()) && !isAdmin) {
            throw new BusinessException(403, "无权修改此文章");
        }
        Set<Long> oldTopics = parseTopicIds(post.getTopicIds());
        Set<Long> newTopics = prepareContent(post, request);
        List<Long> tags = resolveTagIds(request.getTagIds(), request.getTagNames());

        // Editorial updates must not overwrite concurrent counters or moderation fields.
        // Explicit SETs are also necessary when an author clears a nullable field.
        baseMapper.update(null, new LambdaUpdateWrapper<BlogPost>()
                .eq(BlogPost::getId, post.getId())
                .set(BlogPost::getTitle, post.getTitle())
                .set(BlogPost::getSummary, post.getSummary())
                .set(BlogPost::getContent, post.getContent())
                .set(BlogPost::getCategory, post.getCategory())
                .set(BlogPost::getCoverUrl, post.getCoverUrl())
                .set(BlogPost::getTopicIds, post.getTopicIds())
                .set(BlogPost::getUpdateTime, LocalDateTime.now()));
        if (Objects.equals(post.getStatus(), PostStatus.PUBLISHED.getValue())) updateTopics(oldTopics, newTopics);
        blogPostTagMapper.clearMemberships(post.getId());
        savePostTags(post.getId(), tags);
    }

    @Override
    @CacheEvict(value = {CaffeineCacheConfig.TRENDING_CACHE, CaffeineCacheConfig.STATS_CACHE, CaffeineCacheConfig.HOT_TAGS_CACHE}, allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public void updatePost(PostCreateRequest request, Long userId) {
        updatePost(request, userId, false);
    }

    @Override
    @CacheEvict(value = {CaffeineCacheConfig.TRENDING_CACHE, CaffeineCacheConfig.STATS_CACHE, CaffeineCacheConfig.HOT_TAGS_CACHE}, allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public void deletePost(Long postId, Long userId, boolean isAdmin) {
        BlogPost post = requireLiveForChange(postId);
        if (userId == null || (!Objects.equals(userId, post.getUserId()) && !isAdmin)) {
            throw new BusinessException(403, "无权删除此文章");
        }
        baseMapper.update(null, new LambdaUpdateWrapper<BlogPost>().eq(BlogPost::getId, postId)
                .set(BlogPost::getIsDeleted, 1).set(BlogPost::getLikeCount, 0)
                .set(BlogPost::getCollectCount, 0).set(BlogPost::getCommentCount, 0));
        blogCommentMapper.delete(new LambdaQueryWrapper<BlogComment>().eq(BlogComment::getPostId, postId));
        blogLikeMapper.delete(new LambdaQueryWrapper<BlogLike>().eq(BlogLike::getPostId, postId));
        blogCollectMapper.delete(new LambdaQueryWrapper<BlogCollect>().eq(BlogCollect::getPostId, postId));
        blogPostTagMapper.delete(new LambdaQueryWrapper<BlogPostTag>().eq(BlogPostTag::getPostId, postId));
        if (Objects.equals(post.getStatus(), PostStatus.PUBLISHED.getValue())) {
            updateTopics(parseTopicIds(post.getTopicIds()), Set.of());
        }
    }

    @Override
    @CacheEvict(value = {CaffeineCacheConfig.TRENDING_CACHE, CaffeineCacheConfig.STATS_CACHE, CaffeineCacheConfig.HOT_TAGS_CACHE}, allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public void deletePost(Long postId, Long userId) {
        deletePost(postId, userId, false);
    }

    // ==================== 草稿管理 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long saveDraft(Long userId, SaveDraftRequest request) {
        if (userId == null) throw new BusinessException(401, "用户未登录");
        // Lock before looking up any draft, so concurrent autosaves of an article
        // resolve to the same snapshot and only the editor can associate it.
        if (request.getPostId() != null) {
            BlogPost source = requireLiveForChange(request.getPostId());
            if (!userId.equals(source.getUserId()) && !SecurityUtils.isCurrentUserAdmin()) {
                throw new BusinessException(403, "无权修改此文章");
            }
        }
        Long target = request.getDraftId();
        if (target != null) {
            BlogDraft existing = blogDraftMapper.selectById(target);
            if (existing == null) throw new BusinessException(404, "草稿不存在");
            if (!userId.equals(existing.getUserId())) throw new BusinessException(403, "无权修改此草稿");
        } else if (request.getPostId() != null) {
            BlogDraft existing = blogDraftMapper.selectOne(new LambdaQueryWrapper<BlogDraft>()
                    .select(BlogDraft::getId).eq(BlogDraft::getUserId, userId)
                    .eq(BlogDraft::getPostId, request.getPostId())
                    .orderByDesc(BlogDraft::getUpdateTime, BlogDraft::getId).last("LIMIT 1"));
            if (existing != null) target = existing.getId();
        }

        List<Long> tags = resolveTagIds(request.getTagIds(), request.getTagNames());
        BlogDraft draft = new BlogDraft();
        draft.setUserId(userId);
        draft.setTitle(htmlSanitizer.sanitizeRichText(request.getTitle()));
        draft.setContent(htmlSanitizer.sanitizeMarkdown(request.getContent()));
        draft.setSummary(htmlSanitizer.sanitizeRichText(request.getSummary()));
        draft.setCategory(htmlSanitizer.sanitizePlainText(request.getCategory()));
        draft.setCoverImage(htmlSanitizer.sanitizePlainText(request.getCoverImage()));
        draft.setTagIds(tags.isEmpty() ? null : tags.stream().map(String::valueOf).collect(Collectors.joining(",")));
        draft.setTopicId(request.getTopicId());
        draft.setPostId(request.getPostId());
        if (target == null) {
            blogDraftMapper.insert(draft);
            return draft.getId();
        }
        int changed = blogDraftMapper.update(null, new LambdaUpdateWrapper<BlogDraft>()
                .eq(BlogDraft::getId, target).eq(BlogDraft::getUserId, userId)
                .set(BlogDraft::getTitle, draft.getTitle()).set(BlogDraft::getContent, draft.getContent())
                .set(BlogDraft::getSummary, draft.getSummary()).set(BlogDraft::getCategory, draft.getCategory())
                .set(BlogDraft::getCoverImage, draft.getCoverImage()).set(BlogDraft::getTagIds, draft.getTagIds())
                .set(BlogDraft::getTopicId, draft.getTopicId()).set(BlogDraft::getPostId, draft.getPostId())
                .set(BlogDraft::getUpdateTime, LocalDateTime.now()));
        if (changed != 1) throw new BusinessException(409, "草稿已被删除，请另存");
        return target;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteDraft(Long draftId, Long userId, boolean isAdmin) {
        BlogDraft draft = blogDraftMapper.selectById(draftId);
        if (draft == null) {
            throw new BusinessException(404, "草稿不存在");
        }
        if (!Objects.equals(userId, draft.getUserId()) && !isAdmin) {
            throw new BusinessException(403, "无权删除此草稿");
        }

        blogDraftMapper.deleteById(draftId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteDraft(Long draftId, Long userId) {
        deleteDraft(draftId, userId, false);
    }

    // ==================== 管理员操作 ====================

    @Override
    @CacheEvict(value = {CaffeineCacheConfig.TRENDING_CACHE, CaffeineCacheConfig.STATS_CACHE, CaffeineCacheConfig.HOT_TAGS_CACHE}, allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public void adminDeletePost(Long postId, Long adminId) {
        deletePost(postId, adminId, true);
    }

    private BlogPost reviewPending(Long postId, Long reviewerId, PostStatus decision, String reason) {
        BlogPost post = requireLiveForChange(postId);
        if (!Objects.equals(post.getStatus(), PostStatus.PENDING_REVIEW.getValue())) {
            throw new BusinessException(400, "文章不在待审核状态");
        }
        LocalDateTime now = LocalDateTime.now();
        int changed = baseMapper.update(null, new LambdaUpdateWrapper<BlogPost>()
                .eq(BlogPost::getId, postId).eq(BlogPost::getStatus, PostStatus.PENDING_REVIEW.getValue())
                .set(BlogPost::getStatus, decision.getValue()).set(BlogPost::getReviewerId, reviewerId)
                .set(BlogPost::getReviewTime, now).set(BlogPost::getRejectReason, reason)
                .set(BlogPost::getUpdateTime, now));
        if (changed != 1) throw new BusinessException(409, "文章状态已改变，请刷新");
        return post;
    }

    @Override
    @CacheEvict(value = {CaffeineCacheConfig.TRENDING_CACHE, CaffeineCacheConfig.STATS_CACHE, CaffeineCacheConfig.HOT_TAGS_CACHE}, allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public void approvePost(Long postId, Long reviewerId) {
        BlogPost post = reviewPending(postId, reviewerId, PostStatus.PUBLISHED, null);
        updateTopics(Set.of(), parseTopicIds(post.getTopicIds()));
        trendingService.updatePostTrending(postId);

        String approveTitle = "文章审核通过";
        String approveContent = "您的文章《" + post.getTitle() + "》已通过审核，现已正式发布";
        notificationService.sendNotification("AUDIT", approveTitle, approveContent, reviewerId, post.getUserId(), "POST", post.getId());

        log.info("文章审核通过: postId={}, reviewerId={}, title={}", postId, reviewerId, post.getTitle());
    }

    @Override
    @CacheEvict(value = {CaffeineCacheConfig.TRENDING_CACHE, CaffeineCacheConfig.STATS_CACHE, CaffeineCacheConfig.HOT_TAGS_CACHE}, allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public void rejectPost(Long postId, Long reviewerId, String reason) {
        if (reason == null || reason.trim().isEmpty()) {
            throw new BusinessException(400, "驳回原因不能为空");
        }
        if (reason.length() > 500) {
            throw new BusinessException(400, "驳回原因不能超过500字符");
        }

        reason = htmlSanitizer.sanitizePlainText(reason.trim());
        if (reason.isBlank() || reason.length() > 500) throw new BusinessException(400, "请填写有效驳回原因");
        BlogPost post = reviewPending(postId, reviewerId, PostStatus.REJECTED, reason);

        String rejectTitle = "文章审核驳回";
        String rejectContent = "您的文章《" + post.getTitle() + "》未通过审核，驳回原因：" + reason;
        notificationService.sendNotification("AUDIT", rejectTitle, rejectContent, reviewerId, post.getUserId(), "POST", post.getId());

        log.info("文章审核驳回: postId={}, reviewerId={}, reason={}, title={}", postId, reviewerId, reason, post.getTitle());
    }

    // ==================== 委托方法 — 查询 ====================

    @Override
    @Transactional(readOnly = true)
    public PostDetailResponse getPostDetail(Long postId) {
        return postQueryService.getPostDetail(postId);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<PostListResponse> getPostList(PostQueryRequest request) {
        return postQueryService.getPostList(request);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<PostListResponse> advancedSearch(PostAdvancedSearchRequest request) {
        return postQueryService.advancedSearch(request);
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> getSearchSuggestions(String keyword) {
        return postQueryService.getSearchSuggestions(keyword);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<PostListResponse> getMyPosts(Long userId, Integer page, Integer pageSize) {
        return postQueryService.getMyPosts(userId, page, pageSize);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<PostDetailResponse> getAdminPostList(AdminPostQueryRequest request) {
        return postQueryService.getAdminPostList(request);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<PostDetailResponse> getReviewList(String keyword, Integer page, Integer pageSize) {
        return postQueryService.getReviewList(keyword, page, pageSize);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<SaveDraftRequest> getMyDrafts(Long userId, Integer page, Integer pageSize) {
        return postQueryService.getMyDrafts(userId, page, pageSize);
    }

    @Override
    @Transactional(readOnly = true)
    public SaveDraftRequest getLatestDraft(Long userId) {
        return postQueryService.getLatestDraft(userId);
    }

    @Override
    @Transactional(readOnly = true)
    public SaveDraftRequest getDraft(Long draftId, Long userId) {
        return postQueryService.getDraft(draftId, userId);
    }

    // ==================== 委托方法 — 交互 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void incrementViewCount(Long postId, String userKey) {
        postInteractionService.incrementViewCount(postId, userKey);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void incrementViewCount(Long postId) {
        postInteractionService.incrementViewCount(postId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void incrementLikeCount(Long postId) {
        postInteractionService.incrementLikeCount(postId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void decrementLikeCount(Long postId) {
        postInteractionService.decrementLikeCount(postId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void incrementCommentCount(Long postId) {
        postInteractionService.incrementCommentCount(postId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void decrementCommentCount(Long postId, int count) {
        postInteractionService.decrementCommentCount(postId, count);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void incrementCollectCount(Long postId) {
        postInteractionService.incrementCollectCount(postId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void decrementCollectCount(Long postId) {
        postInteractionService.decrementCollectCount(postId);
    }

    // ==================== 私有工具方法 ====================

    private Set<Long> parseTopicIds(String topicIdsJson) {
        if (topicIdsJson == null || topicIdsJson.isEmpty()) {
            return java.util.Collections.emptySet();
        }
        try {
            return new java.util.HashSet<>(cn.hutool.json.JSONUtil.toList(topicIdsJson, Long.class));
        } catch (Exception e) {
            return java.util.Collections.emptySet();
        }
    }

    private void savePostTags(Long postId, List<Long> tagIds) {
        if (tagIds == null || tagIds.isEmpty()) {
            return;
        }
        blogPostTagMapper.batchInsertPostTags(postId, tagIds);
    }

    private void validateTagIds(List<Long> tagIds) {
        if (tagIds == null || tagIds.isEmpty()) {
            return;
        }
        List<BlogTag> existingTags = blogTagMapper.selectBatchIds(tagIds);
        if (existingTags.size() != tagIds.size()) {
            throw new BusinessException(400, "部分标签ID不存在");
        }
    }

    private List<Long> resolveTagIds(List<Long> tagIds, List<String> tagNames) {
        Set<Long> ids = new LinkedHashSet<>();
        if (tagIds != null) ids.addAll(tagIds);
        if (ids.contains(null) || ids.size() > 20 || (tagNames != null && tagNames.size() > 20)) {
            throw new BusinessException(400, "请选择有效标签，最多20个");
        }
        validateTagIds(List.copyOf(ids));
        if (tagNames != null) tagNames.stream().filter(Objects::nonNull).map(String::trim).distinct()
                .map(blogTagService::getOrCreateTag).filter(Objects::nonNull).forEach(ids::add);
        if (ids.size() > 20) throw new BusinessException(400, "最多20个标签");
        return List.copyOf(ids);
    }
}
