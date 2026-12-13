package com.example.edu_project.service.post.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.edu_project.common.enums.IsDeleted;
import com.example.edu_project.common.enums.PostStatus;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.dto.post.AdminPostQueryRequest;
import com.example.edu_project.dto.post.PostAdvancedSearchRequest;
import com.example.edu_project.dto.post.PostQueryRequest;
import com.example.edu_project.dto.post.SaveDraftRequest;
import com.example.edu_project.entity.*;
import com.example.edu_project.mapper.*;
import com.example.edu_project.service.post.PostQueryService;
import com.example.edu_project.service.content.TopicService;
import com.example.edu_project.vo.post.PostDetailResponse;
import com.example.edu_project.vo.post.PostListResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 帖子查询服务实现 — 负责帖子查询、搜索、分页
 */
@Slf4j
@Service
public class PostQueryServiceImpl extends ServiceImpl<BlogPostMapper, BlogPost> implements PostQueryService {

    @Autowired
    private SqlSessionFactory sqlSessions;

    @Autowired
    private BlogPostTagMapper blogPostTagMapper;

    @Autowired
    private SysUserMapper sysUserMapper;

    @Autowired
    private BlogDraftMapper blogDraftMapper;

    @Autowired
    private TopicService topicService;

    @Override
    @Transactional(readOnly = true)
    public PostDetailResponse getPostDetail(Long postId) {
        BlogPost post = this.getById(postId);
        if (post == null) {
            throw new BusinessException(404, "文章不存在");
        }
        if (post.getIsDeleted() != null && post.getIsDeleted() == IsDeleted.DELETED.getValue()) {
            throw new BusinessException(404, "文章不存在");
        }

        Long currentUserId = com.example.edu_project.utils.SecurityUtils.getCurrentUserIdOrNull();
        boolean isAuthor = currentUserId != null && currentUserId.equals(post.getUserId());

        if (post.getStatus() == null || post.getStatus() != PostStatus.PUBLISHED.getValue()) {
            if (!isAuthor) {
                throw new BusinessException(404, "文章不存在");
            }
        }

        SysUser author = sysUserMapper.selectOne(authorFields().eq(SysUser::getId, post.getUserId()));
        String topic = getTopicNames(List.of(post)).get(post.getTopicId());
        PostDetailResponse response = convertToDetailResponse(post, author, getTagsByPostId(postId), topic);
        // Review metadata belongs to the management view, never the public response.
        response.setReviewerId(null);
        response.setReviewTime(null);
        response.setRejectReason(null);
        return response;
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<PostListResponse> getPostList(PostQueryRequest request) {
        return cards(request.getPageNum(), request.getPageSize(), request.getUserId(), request.getCategory(),
                request.getKeyword(), request.getTagId(), null, request.getSort(), false);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<PostListResponse> advancedSearch(PostAdvancedSearchRequest request) {
        return cards(request.getPageNum(), request.getPageSize(), request.getUserId(), request.getCategory(),
                request.getKeyword(), request.getTagId(), request.getTopicId(), request.getSortBy(), true);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<PostListResponse> getMyPosts(Long userId, Integer page, Integer pageSize) {
        if (userId == null) throw new BusinessException(401, "用户未登录");
        return cards(page, pageSize, userId, null, null, null, null, "latest", false);
    }

    // Public cards never project bodies or review fields. Filter before pagination;
    // neither author-specific results nor arbitrary search strings enter a global cache.
    private IPage<PostListResponse> cards(Integer number, Integer size, Long author, String category,
                                          String keyword, Long tag, Long topic, String sort, boolean advanced) {
        LambdaQueryWrapper<BlogPost> q = criteria(keyword, category, author, advanced)
                .select(BlogPost::getId, BlogPost::getUserId, BlogPost::getTitle, BlogPost::getSummary,
                        BlogPost::getCategory, BlogPost::getTopicIds, BlogPost::getViewCount, BlogPost::getLikeCount,
                        BlogPost::getCommentCount, BlogPost::getCollectCount, BlogPost::getShareCount,
                        BlogPost::getCreateTime, BlogPost::getCoverUrl)
                .eq(BlogPost::getStatus, PostStatus.PUBLISHED.getValue());
        if (tag != null) {
            q.apply("id IN (SELECT pt.post_id FROM blog_post_tag pt JOIN blog_tag t ON t.id = pt.tag_id "
                    + "WHERE pt.is_deleted = 0 AND t.is_deleted = 0 AND pt.tag_id = {0})", tag);
        }
        if (topic != null) {
            q.apply("EXISTS (SELECT 1 FROM blog_topic WHERE id = {0} AND status = 1 AND is_deleted = 0)", topic);
            String dialect = sqlSessions.getConfiguration().getDatabaseId();
            if ("sqlite".equals(dialect)) {
                q.apply("EXISTS (SELECT 1 FROM json_each(CASE WHEN json_valid(topic_ids) THEN topic_ids "
                        + "ELSE '[]' END) item WHERE item.type = 'integer' AND item.value = {0})", topic);
            } else if ("mysql".equals(dialect)) {
                q.apply("JSON_CONTAINS(topic_ids, CAST({0} AS JSON))", topic);
            } else {
                q.apply("REGEXP_LIKE(topic_ids, {0})", "(?:\\[|,)\\s*" + topic + "\\s*(?:,|\\])");
            }
        }
        if ("hot".equals(sort) || "view".equalsIgnoreCase(sort)) q.orderByDesc(BlogPost::getViewCount);
        else if ("essence".equals(sort) || "like".equalsIgnoreCase(sort)) q.orderByDesc(BlogPost::getLikeCount);
        else q.orderByDesc(BlogPost::getCreateTime);
        return assemble(page(new Page<>(positive(number, 1), positive(size, 10)), q.orderByDesc(BlogPost::getId)),
                this::convertToListResponse);
    }

    private int positive(Integer value, int fallback) {
        return value == null || value < 1 ? fallback : value;
    }

    private LambdaQueryWrapper<BlogPost> criteria(String keyword, String category, Long author, boolean summary) {
        LambdaQueryWrapper<BlogPost> q = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            String pattern = contains(keyword.trim());
            q.and(w -> w.apply("title LIKE {0} ESCAPE '!'", pattern)
                    .or().apply("content LIKE {0} ESCAPE '!'", pattern)
                    .or(summary).apply(summary, "summary LIKE {0} ESCAPE '!'", pattern));
        }
        if (category != null && !category.isBlank()) q.eq(BlogPost::getCategory, category.trim());
        return q.eq(author != null, BlogPost::getUserId, author);
    }

    private String contains(String text) {
        return "%" + text.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    private LambdaQueryWrapper<SysUser> authorFields() {
        return new LambdaQueryWrapper<SysUser>().select(SysUser::getId, SysUser::getUsername,
                SysUser::getNickname, SysUser::getAvatar);
    }

    @FunctionalInterface
    private interface Row<T> {
        T convert(BlogPost post, SysUser author, List<PostDetailResponse.TagVO> tags, String topicName);
    }

    private <T> IPage<T> assemble(IPage<BlogPost> page, Row<T> row) {
        List<BlogPost> posts = page.getRecords();
        Page<T> result = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        if (posts.isEmpty()) return result;
        List<Long> authors = posts.stream().map(BlogPost::getUserId).distinct().toList();
        Map<Long, SysUser> users = sysUserMapper.selectList(authorFields().in(SysUser::getId, authors))
                .stream().collect(Collectors.toMap(SysUser::getId, u -> u));
        Map<Long, List<PostDetailResponse.TagVO>> tags = getTagsMapByPostIds(posts.stream().map(BlogPost::getId).toList());
        Map<Long, String> topics = getTopicNames(posts);
        result.setRecords(posts.stream().map(p -> row.convert(p, users.get(p.getUserId()),
                tags.get(p.getId()), topics.get(p.getTopicId()))).toList());
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> getSearchSuggestions(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return Collections.emptyList();
        }

        if (keyword.trim().length() > 200) {
            keyword = keyword.trim().substring(0, 200);
        }

        if (keyword.trim().length() < 2) {
            return Collections.emptyList();
        }

        LambdaQueryWrapper<BlogPost> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(BlogPost::getStatus, 1)
                .ne(BlogPost::getIsDeleted, 1)
                .apply("title LIKE {0} ESCAPE '!'", contains(keyword.trim()))
                .select(BlogPost::getTitle)
                .orderByDesc(BlogPost::getViewCount, BlogPost::getId);

        List<BlogPost> posts = this.page(new Page<>(1, 10, false), wrapper).getRecords();
        return posts.stream()
                .map(BlogPost::getTitle)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<PostDetailResponse> getAdminPostList(AdminPostQueryRequest request) {
        LambdaQueryWrapper<BlogPost> q = criteria(request.getKeyword(), request.getCategory(), request.getUserId(), false);
        q.eq(request.getStatus() != null, BlogPost::getStatus, request.getStatus());
        return details(request.getPageNum(), request.getPageSize(), q);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<PostDetailResponse> getReviewList(String keyword, Integer page, Integer pageSize) {
        return details(page, pageSize, criteria(keyword, null, null, false)
                .eq(BlogPost::getStatus, PostStatus.PENDING_REVIEW.getValue()));
    }

    private IPage<PostDetailResponse> details(Integer number, Integer size, LambdaQueryWrapper<BlogPost> q) {
        q.orderByDesc(BlogPost::getCreateTime, BlogPost::getId);
        return assemble(page(new Page<>(positive(number, 1), positive(size, 10)), q), this::convertToDetailResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<SaveDraftRequest> getMyDrafts(Long userId, Integer page, Integer pageSize) {
        if (page == null || page < 1) page = 1;
        if (pageSize == null || pageSize < 1) pageSize = 10;
        Page<BlogDraft> pageObj = new Page<>(page, pageSize);

        LambdaQueryWrapper<BlogDraft> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(BlogDraft::getUserId, userId)
                .orderByDesc(BlogDraft::getUpdateTime, BlogDraft::getId);

        IPage<BlogDraft> draftPage = blogDraftMapper.selectPage(pageObj, wrapper);

        IPage<SaveDraftRequest> result = new Page<>(draftPage.getCurrent(), draftPage.getSize(), draftPage.getTotal());
        result.setRecords(draftPage.getRecords().stream()
                .map(this::convertToSaveDraftRequest)
                .collect(Collectors.toList()));

        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public SaveDraftRequest getLatestDraft(Long userId) {
        LambdaQueryWrapper<BlogDraft> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(BlogDraft::getUserId, userId)
                .orderByDesc(BlogDraft::getUpdateTime, BlogDraft::getId)
                .last("LIMIT 1");
        BlogDraft draft = blogDraftMapper.selectOne(wrapper);

        if (draft == null) {
            return null;
        }

        return convertToSaveDraftRequest(draft);
    }

    @Override
    @Transactional(readOnly = true)
    public SaveDraftRequest getDraft(Long draftId, Long userId) {
        BlogDraft draft = blogDraftMapper.selectById(draftId);
        if (draft == null) {
            throw new BusinessException(404, "草稿不存在");
        }
        if (!Objects.equals(userId, draft.getUserId())) {
            throw new BusinessException(403, "无权查看此草稿");
        }

        return convertToSaveDraftRequest(draft);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<PostDetailResponse.TagVO>> getTagsMapByPostIds(List<Long> postIds) {
        if (postIds == null || postIds.isEmpty()) return Map.of();
        Map<Long, List<PostDetailResponse.TagVO>> tags = new HashMap<>();
        for (var link : blogPostTagMapper.selectActiveTags(postIds)) {
            PostDetailResponse.TagVO tag = new PostDetailResponse.TagVO();
            tag.setId(link.tagId());
            tag.setName(link.name());
            tags.computeIfAbsent(link.postId(), unused -> new ArrayList<>()).add(tag);
        }
        return tags;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PostDetailResponse.TagVO> getTagsByPostId(Long postId) {
        return getTagsMapByPostIds(List.of(postId)).getOrDefault(postId, List.of());
    }

    private Map<Long, String> getTopicNames(List<BlogPost> posts) {
        List<Long> ids = posts.stream().map(BlogPost::getTopicId).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return new HashMap<>();
        return topicService.listByIds(ids).stream().filter(t -> Objects.equals(t.getStatus(), 1))
                .collect(Collectors.toMap(Topic::getId, Topic::getName));
    }

    private void setCommonPostFields(PostListResponse response, BlogPost post, SysUser user, List<PostDetailResponse.TagVO> tags, String topicName) {
        response.setId(post.getId());
        response.setUserId(post.getUserId());
        response.setTitle(post.getTitle());
        response.setSummary(post.getSummary());
        response.setCategory(post.getCategory());
        response.setViewCount(post.getViewCount() != null ? post.getViewCount() : 0L);
        response.setLikeCount(post.getLikeCount());
        response.setCommentCount(post.getCommentCount());
        response.setCollectCount(post.getCollectCount());
        response.setShareCount(post.getShareCount());
        response.setCreateTime(post.getCreateTime());
        response.setCoverImage(post.getCoverUrl());
        response.setTopicId(topicName == null ? null : post.getTopicId());
        response.setTopicName(topicName);

        if (user != null) {
            response.setUsername(user.getUsername());
            response.setNickname(user.getNickname());
            response.setAvatar(user.getAvatar());
        }

        if (tags != null) {
            response.setTags(tags.stream()
                    .map(tag -> {
                        PostListResponse.TagVO tagVO = new PostListResponse.TagVO();
                        tagVO.setId(tag.getId());
                        tagVO.setName(tag.getName());
                        return tagVO;
                    })
                    .collect(Collectors.toList()));
        } else {
            response.setTags(Collections.emptyList());
        }
    }

    private PostListResponse convertToListResponse(BlogPost post, SysUser user, List<PostDetailResponse.TagVO> tags, String topicName) {
        PostListResponse response = new PostListResponse();
        setCommonPostFields(response, post, user, tags, topicName);
        return response;
    }

    private void setCommonPostFields(PostDetailResponse response, BlogPost post, SysUser user, List<PostDetailResponse.TagVO> tags, String topicName) {
        response.setId(post.getId());
        response.setUserId(post.getUserId());
        response.setTitle(post.getTitle());
        response.setSummary(post.getSummary());
        response.setCategory(post.getCategory());
        response.setViewCount(post.getViewCount() != null ? post.getViewCount() : 0L);
        response.setLikeCount(post.getLikeCount());
        response.setCommentCount(post.getCommentCount());
        response.setCollectCount(post.getCollectCount());
        response.setStatus(post.getStatus());
        response.setReviewerId(post.getReviewerId());
        response.setReviewTime(post.getReviewTime());
        response.setRejectReason(post.getRejectReason());
        response.setCreateTime(post.getCreateTime());
        response.setUpdateTime(post.getUpdateTime());
        response.setCoverImage(post.getCoverUrl());
        response.setTopicId(topicName == null ? null : post.getTopicId());
        response.setTopicName(topicName);

        if (user != null) {
            response.setUsername(user.getUsername());
            response.setNickname(user.getNickname());
            response.setAvatar(user.getAvatar());
        }

        response.setTags(tags != null ? tags : Collections.emptyList());
    }

    private PostDetailResponse convertToDetailResponse(BlogPost post, SysUser user, List<PostDetailResponse.TagVO> tags, String topicName) {
        PostDetailResponse response = new PostDetailResponse();
        setCommonPostFields(response, post, user, tags, topicName);
        response.setContent(post.getContent());
        return response;
    }

    private SaveDraftRequest convertToSaveDraftRequest(BlogDraft draft) {
        SaveDraftRequest request = new SaveDraftRequest();
        request.setDraftId(draft.getId());
        request.setTitle(draft.getTitle());
        request.setContent(draft.getContent());
        request.setSummary(draft.getSummary());
        request.setCategory(draft.getCategory());
        request.setPostId(draft.getPostId());
        request.setTopicId(draft.getTopicId());

        if (draft.getTagIds() != null && !draft.getTagIds().isEmpty()) {
            try {
                String[] tagIdStrs = draft.getTagIds().split(",");
                request.setTagIds(java.util.Arrays.stream(tagIdStrs)
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .map(Long::parseLong)
                        .collect(Collectors.toList()));
            } catch (NumberFormatException e) {
                log.warn("草稿 tagIds 格式错误: draftId={}, tagIds={}", draft.getId(), draft.getTagIds());
            }
        }

        request.setCoverImage(draft.getCoverImage());

        return request;
    }
}
