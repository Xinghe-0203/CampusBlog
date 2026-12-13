package com.example.edu_project.service.social.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.edu_project.common.enums.PostStatus;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.*;
import com.example.edu_project.event.LikeCreatedEvent;
import com.example.edu_project.mapper.*;
import com.example.edu_project.service.social.BlogLikeService;
import com.example.edu_project.service.post.BlogPostService;
import com.example.edu_project.service.content.TrendingService;
import com.example.edu_project.vo.post.LikeItemVO;
import com.example.edu_project.vo.post.LikeResultVO;
import com.example.edu_project.vo.post.LikeStatusVO;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 点赞服务实现类
 */
@Service
@RequiredArgsConstructor
public class BlogLikeServiceImpl extends ServiceImpl<BlogLikeMapper, BlogLike> implements BlogLikeService {

    private final SocialPostMapper socialPostMapper;
    private final BlogPostService blogPostService;
    private final ApplicationEventPublisher eventPublisher;
    private final TrendingService trendingService;
    private final BlogPostMapper blogPostMapper;
    private final SysUserMapper sysUserMapper;
    private final BlogPostTagMapper blogPostTagMapper;
    private final BlogTagMapper blogTagMapper;
    private final BlogLikeMapper blogLikeMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LikeResultVO toggleLike(Long postId, Long userId) {
        socialPostMapper.lockPost(postId);
        BlogPost post = blogPostMapper.selectById(postId);
        if (post == null || !Integer.valueOf(1).equals(post.getStatus())) {
            throw new BusinessException(404, "文章不存在");
        }

        BlogLike edge = blogLikeMapper.selectRawByUserAndPost(userId, postId);
        boolean enable = edge == null || Integer.valueOf(1).equals(edge.getIsDeleted());
        if (enable) {
            if (edge == null) {
                edge = new BlogLike();
                edge.setUserId(userId);
                edge.setPostId(postId);
                save(edge);
            } else {
                blogLikeMapper.logicalRestoreById(edge.getId(), java.time.LocalDateTime.now());
            }
            blogPostService.incrementLikeCount(postId);
            eventPublisher.publishEvent(new LikeCreatedEvent(userId, post.getUserId(), postId, post.getTitle()));
        } else {
            blogLikeMapper.logicalDeleteById(edge.getId());
            blogPostService.decrementLikeCount(postId);
        }
        trendingService.updatePostTrending(postId);

        LikeResultVO result = new LikeResultVO();
        result.setAction(enable ? "like" : "unlike");
        result.setLikeCount(blogPostMapper.selectById(postId).getLikeCount());
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public LikeStatusVO checkLikeStatus(Long postId, Long userId) {
        LikeStatusVO status = new LikeStatusVO();

        // 检查是否已点赞
        boolean liked = hasLiked(postId, userId);
        status.setLiked(liked);

        // 获取文章点赞数
        BlogPost post = blogPostService.getById(postId);
        if (post != null) {
            status.setLikeCount(post.getLikeCount());
        } else {
            status.setLikeCount(0);
        }

        return status;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasLiked(Long postId, Long userId) {
        if (userId == null) {
            return false;
        }
        // 使用自定义 SQL 绕过 @TableLogic，兼容 is_deleted = 0 和 NULL
        BlogLike like = blogLikeMapper.selectActiveByUserAndPost(userId, postId);
        return like != null;
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<LikeItemVO> getMyLikes(Long userId, Integer page, Integer pageSize) {
        // 使用自定义 SQL 绕过 @TableLogic，兼容 is_deleted = 0 和 NULL 的历史数据
        long offset = (page - 1L) * pageSize;
        List<BlogLike> records = pageSize > 0 ? blogLikeMapper.selectPageByUserId(userId, offset, pageSize) : List.of();
        Long total = blogLikeMapper.countByUserId(userId);

        Page<BlogLike> likeResult = new Page<>(page, pageSize, total != null ? total : 0);
        likeResult.setRecords(records);

        if (likeResult.getRecords().isEmpty()) {
            return new Page<>(page, pageSize, likeResult.getTotal());
        }

        // 获取所有文章ID
        List<Long> postIds = likeResult.getRecords().stream()
                .map(BlogLike::getPostId)
                .distinct()
                .collect(Collectors.toList());

        // 批量查询文章
        List<BlogPost> posts = blogPostMapper.selectBatchIds(postIds);
        // 过滤掉未发布的文章和已删除的文章
        posts = posts.stream()
                .filter(p -> p.getStatus() != null && p.getStatus() == PostStatus.PUBLISHED.getValue())
                .filter(p -> p.getIsDeleted() == null || p.getIsDeleted() != 1)
                .collect(Collectors.toList());
        Map<Long, BlogPost> postMap = posts.stream()
                .collect(Collectors.toMap(BlogPost::getId, p -> p, (a, b) -> a));

        // 获取所有作者ID
        List<Long> authorIds = posts.stream()
                .map(BlogPost::getUserId)
                .distinct()
                .collect(Collectors.toList());
        List<SysUser> users = authorIds.isEmpty() ? List.of() : sysUserMapper.selectBatchIds(authorIds);
        Map<Long, SysUser> userMap = users.stream()
                .collect(Collectors.toMap(SysUser::getId, u -> u, (a, b) -> a));

        // 获取所有文章标签
        LambdaQueryWrapper<BlogPostTag> tagWrapper = new LambdaQueryWrapper<>();
        tagWrapper.in(BlogPostTag::getPostId, postIds);
        List<BlogPostTag> postTags = blogPostTagMapper.selectList(tagWrapper);

        // 获取标签详情
        List<Long> tagIds = postTags.stream()
                .map(BlogPostTag::getTagId)
                .distinct()
                .collect(Collectors.toList());
        List<BlogTag> tags = tagIds.isEmpty() ? List.of() : blogTagMapper.selectBatchIds(tagIds);
        Map<Long, String> tagNameMap = tags.stream()
                .collect(Collectors.toMap(BlogTag::getId, BlogTag::getName, (a, b) -> a));

        // 按文章分组标签
        Map<Long, List<String>> postTagsMap = postTags.stream()
                .collect(Collectors.groupingBy(
                        BlogPostTag::getPostId,
                        Collectors.mapping(pt -> tagNameMap.get(pt.getTagId()), Collectors.toList())
                ));

        // 构建返回结果
        List<LikeItemVO> items = likeResult.getRecords().stream()
                .map(like -> {
                    LikeItemVO item = new LikeItemVO();
                    item.setLikeId(like.getId());
                    item.setPostId(like.getPostId());
                    item.setLikeTime(like.getCreateTime());

                    BlogPost post = postMap.get(like.getPostId());
                    if (post != null) {
                        item.setTitle(post.getTitle());
                        item.setSummary(post.getSummary());
                        item.setCategory(post.getCategory());
                        item.setViewCount(post.getViewCount() != null ? post.getViewCount() : 0L);
                        item.setLikeCount(post.getLikeCount());
                        item.setCommentCount(post.getCommentCount());
                        item.setCollectCount(post.getCollectCount());

                        SysUser author = userMap.get(post.getUserId());
                        if (author != null) {
                            item.setAuthorId(author.getId());
                            item.setAuthorNickname(author.getNickname());
                            item.setAuthorAvatar(author.getAvatar());
                        }
                    } else {
                        item.setTitle("文章已删除");
                    }
                    return item;
                })
                .collect(Collectors.toList());

        IPage<LikeItemVO> resultPage = new Page<>(
                likeResult.getCurrent(),
                likeResult.getSize(),
                likeResult.getTotal()
        );
        resultPage.setRecords(items);
        return resultPage;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Boolean> checkLikeStatusBatch(List<Long> postIds, Long userId) {
        if (postIds == null || postIds.isEmpty()) {
            return List.of();
        }
        // 使用自定义 SQL 绕过 @TableLogic，兼容 is_deleted = 0 和 NULL 的历史数据
        List<Long> likedPostIds = blogLikeMapper.selectActivePostIdsByUserAndPosts(userId, postIds);
        java.util.Set<Long> likedSet = new java.util.HashSet<>(likedPostIds);

        return postIds.stream()
                .map(likedSet::contains)
                .collect(Collectors.toList());
    }
}
