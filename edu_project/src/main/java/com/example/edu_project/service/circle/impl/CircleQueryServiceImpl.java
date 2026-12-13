package com.example.edu_project.service.circle.impl;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.edu_project.common.enums.BooleanStatus;
import com.example.edu_project.common.enums.PostStatus;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.*;
import com.example.edu_project.mapper.*;
import com.example.edu_project.service.circle.CircleQueryService;
import com.example.edu_project.service.content.TopicService;
import com.example.edu_project.utils.TimeUtils;
import com.example.edu_project.vo.circle.CirclePostVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 校友圈查询服务实现 — 负责圈子查询、搜索
 */
@Service
@RequiredArgsConstructor
public class CircleQueryServiceImpl extends ServiceImpl<CirclePostMapper, CirclePost> implements CircleQueryService {

    private final org.apache.ibatis.session.SqlSessionFactory sessionFactory;
    private final SysUserMapper sysUserMapper;
    private final CircleVisibility visibility;
    private final CircleLikeMapper circleLikeMapper;
    private final CircleRepostMapper circleRepostMapper;
    private final TopicService topicService;

    private List<CirclePostVO> feed(LambdaQueryWrapper<CirclePost> query, int page, int size,
                                    Long viewer, boolean pinnedFirst) {
        query.orderByDesc(pinnedFirst, CirclePost::getIsTop)
                .orderByDesc(CirclePost::getCreateTime, CirclePost::getId);
        // 列表接口只返回本页记录，跳过无用的 COUNT。
        return convertToVOList(page(new Page<>(page, size, false), query).getRecords(), viewer);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CirclePostVO> getRecommendFeed(int page, int pageSize, Long currentUserId) {
        return feed(visibility.visibleTo(currentUserId), page, pageSize, currentUserId, true);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CirclePostVO> getFollowingFeed(int page, int pageSize, Long userId) {
        if (userId == null) return List.of();
        return feed(visibility.following(userId), page, pageSize, userId, true);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CirclePostVO getPostDetail(Long postId, Long currentUserId) {
        CirclePost post = this.getById(postId);
        if (post == null || !Objects.equals(post.getStatus(), 1)) {
            throw new BusinessException(404, "动态不存在");
        }

        if (!visibility.mayRead(post, currentUserId)) {
            throw new BusinessException(403, "无权查看此动态");
        }

        baseMapper.incrementViewCount(postId);
        post.setViewCount(Objects.requireNonNullElse(post.getViewCount(), 0L) + 1);

        List<CirclePost> posts = Collections.singletonList(post);
        List<CirclePostVO> voList = convertToVOList(posts, currentUserId);
        return voList.isEmpty() ? null : voList.get(0);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CirclePostVO> searchPosts(String keyword, int page, int pageSize, Long currentUserId) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return Collections.emptyList();
        }
        if (keyword.length() > 200) {
            throw new BusinessException(400, "搜索关键词不能超过200字符");
        }

        return feed(visibility.visibleTo(currentUserId).like(CirclePost::getContent, keyword.trim()),
                page, pageSize, currentUserId, false);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CirclePostVO> getPostsByTopic(Long topicId, int page, int pageSize, Long currentUserId) {
        Topic topic = topicService.getById(topicId);
        if (topic == null || topic.getStatus() != 1) {
            throw new BusinessException(404, "话题不存在");
        }

        String dialect = sessionFactory.getConfiguration().getDatabaseId();
        LambdaQueryWrapper<CirclePost> query = visibility.visibleTo(currentUserId);
        if ("sqlite".equals(dialect)) {
            query.apply("EXISTS (SELECT 1 FROM json_each(blog_circle_post.topic_ids) "
                    + "WHERE CAST(value AS INTEGER) = {0})", topicId);
        } else if ("mysql".equals(dialect)) {
            query.apply("JSON_CONTAINS(topic_ids, CAST({0} AS JSON))", topicId);
        } else {
            // H2 的测试表使用文本 JSON，保留完整数字边界，避免 2 匹配 12。
            query.apply("REPLACE(REPLACE(REPLACE(topic_ids, ' ', ''), '[', ','), ']', ',') LIKE {0}",
                    "%," + topicId + ",%");
        }
        return feed(query, page, pageSize, currentUserId, true);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<CirclePostVO> getUserPosts(Long targetUserId, int page, int pageSize, Long currentUserId) {
        IPage<CirclePost> postPage = this.page(new Page<>(page, pageSize),
                visibility.visibleTo(currentUserId).eq(CirclePost::getUserId, targetUserId)
                        .orderByDesc(CirclePost::getCreateTime, CirclePost::getId));
        IPage<CirclePostVO> result = new Page<>(postPage.getCurrent(), postPage.getSize(), postPage.getTotal());
        result.setRecords(convertToVOList(postPage.getRecords(), currentUserId));
        return result;
    }

    private List<CirclePostVO> convertToVOList(List<CirclePost> posts, Long currentUserId) {
        if (posts.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> likedPostIds = new HashSet<>();
        Set<Long> repostedPostIds = new HashSet<>();
        if (currentUserId != null && !posts.isEmpty()) {
            List<Long> postIds = posts.stream().map(CirclePost::getId).collect(Collectors.toList());

            LambdaQueryWrapper<CircleLike> likeWrapper = new LambdaQueryWrapper<>();
            likeWrapper.eq(CircleLike::getUserId, currentUserId)
                       .eq(CircleLike::getIsDeleted, 0)
                       .in(CircleLike::getPostId, postIds);
            List<CircleLike> likes = circleLikeMapper.selectList(likeWrapper);
            likedPostIds = new HashSet<>(likes.stream().map(CircleLike::getPostId).toList());

            LambdaQueryWrapper<CircleRepost> repostWrapper = new LambdaQueryWrapper<>();
            repostWrapper.eq(CircleRepost::getUserId, currentUserId)
                         .eq(CircleRepost::getIsDeleted, 0)
                         .in(CircleRepost::getOriginalPostId, postIds);
            List<CircleRepost> reposts = circleRepostMapper.selectList(repostWrapper);
            repostedPostIds = new HashSet<>(reposts.stream().map(CircleRepost::getOriginalPostId).toList());
        }

        final Set<Long> finalLikedPostIds = likedPostIds;
        final Set<Long> finalRepostedPostIds = repostedPostIds;

        Set<Long> userIds = new HashSet<>();
        posts.forEach(post -> {
            if (post.getUserId() != null) userIds.add(post.getUserId());
            if (post.getRepostUserId() != null) userIds.add(post.getRepostUserId());
        });

        List<Long> repostIds = posts.stream()
                .map(CirclePost::getRepostId)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());

        Map<Long, CirclePost> repostPostMap = new HashMap<>();
        if (!repostIds.isEmpty()) {
            this.list(visibility.visibleTo(currentUserId).in(CirclePost::getId, repostIds)).forEach(post -> {
                repostPostMap.put(post.getId(), post);
                userIds.add(post.getUserId());
            });
        }

        Map<Long, SysUser> userMap = new HashMap<>();
        if (!userIds.isEmpty()) {
            sysUserMapper.selectBatchIds(userIds).forEach(user -> userMap.put(user.getId(), user));
        }

        Map<Long, String> topicNameMap = new HashMap<>();
        Set<Long> allTopicIds = posts.stream()
                .map(CirclePost::getTopicIds)
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .collect(Collectors.toSet());
        if (!allTopicIds.isEmpty()) {
            topicService.listByIds(allTopicIds).stream()
                    .filter(t -> t.getStatus() == PostStatus.PUBLISHED.getValue())
                    .forEach(t -> topicNameMap.put(t.getId(), t.getName()));
        }

        return posts.stream().map(post -> {
            CirclePostVO vo = new CirclePostVO();
            vo.setId(post.getId());
            vo.setContent(post.getContent());
            vo.setContentType(post.getContentType());
            vo.setLocation(post.getLocation());
            vo.setLikeCount(post.getLikeCount());
            vo.setCommentCount(post.getCommentCount());
            vo.setRepostCount(post.getRepostCount());
            vo.setViewCount(post.getViewCount() != null ? post.getViewCount() : 0L);
            vo.setIsTop(post.getIsTop() == BooleanStatus.ENABLE.getValue());
            vo.setIsLiked(finalLikedPostIds.contains(post.getId()));
            vo.setIsReposted(finalRepostedPostIds.contains(post.getId()));
            vo.setVisibility(post.getVisibility());
            vo.setAllowComment(post.getAllowComment());
            vo.setAllowRepost(post.getAllowRepost());
            vo.setCreateTime(post.getCreateTime());
            vo.setTimeAgo(TimeUtils.getTimeAgo(post.getCreateTime()));

            if (StrUtil.isNotBlank(post.getImageUrls())) {
                vo.setImages(cn.hutool.json.JSONUtil.toList(post.getImageUrls(), String.class));
            } else {
                vo.setImages(new ArrayList<>());
            }

            if (StrUtil.isNotBlank(post.getVideoUrls())) {
                vo.setVideos(cn.hutool.json.JSONUtil.toList(post.getVideoUrls(), String.class));
            } else {
                vo.setVideos(new ArrayList<>());
            }

            SysUser user = userMap.get(post.getUserId());
            if (user != null) {
                vo.setUserId(user.getId());
                vo.setUserUsername(user.getUsername());
                vo.setUserNickname(user.getNickname());
                vo.setUserAvatar(user.getAvatar());
            }

            if (post.getRepostId() != null) {
                CirclePost repostPost = repostPostMap.get(post.getRepostId());
                if (repostPost != null) {
                    CirclePostVO repostVO = new CirclePostVO();
                    repostVO.setId(repostPost.getId());
                    repostVO.setContent(repostPost.getContent());
                    repostVO.setContentType(repostPost.getContentType());
                    repostVO.setVisibility(repostPost.getVisibility());
                    repostVO.setAllowComment(repostPost.getAllowComment());
                    repostVO.setAllowRepost(repostPost.getAllowRepost());

                    SysUser repostUser = userMap.get(repostPost.getUserId());
                    if (repostUser != null) {
                        repostVO.setUserId(repostUser.getId());
                        repostVO.setUserUsername(repostUser.getUsername());
                        repostVO.setUserNickname(repostUser.getNickname());
                        repostVO.setUserAvatar(repostUser.getAvatar());
                    }

                    if (StrUtil.isNotBlank(repostPost.getImageUrls())) {
                        repostVO.setImages(cn.hutool.json.JSONUtil.toList(repostPost.getImageUrls(), String.class));
                    }

                    repostVO.setCreateTime(repostPost.getCreateTime());
                    repostVO.setTimeAgo(TimeUtils.getTimeAgo(repostPost.getCreateTime()));

                    vo.setRepostPost(repostVO);
                } else {
                    vo.setOriginalPostHidden(true);
                }
            }

            List<Long> rawTopicIds = post.getTopicIds();
            if (rawTopicIds != null && !rawTopicIds.isEmpty()) {
                List<Long> validIds = rawTopicIds.stream()
                        .filter(topicNameMap::containsKey)
                        .collect(Collectors.toList());
                vo.setTopicIds(validIds);
                vo.setTopicNames(validIds.stream()
                        .map(topicNameMap::get)
                        .collect(Collectors.toList()));
            } else {
                vo.setTopicIds(new ArrayList<>());
                vo.setTopicNames(new ArrayList<>());
            }

            return vo;
        }).collect(Collectors.toList());
    }
}
