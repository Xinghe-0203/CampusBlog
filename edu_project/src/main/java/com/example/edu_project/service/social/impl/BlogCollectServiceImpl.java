package com.example.edu_project.service.social.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.edu_project.common.enums.PostStatus;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.*;
import com.example.edu_project.event.CollectCreatedEvent;
import com.example.edu_project.mapper.*;
import com.example.edu_project.service.social.BlogCollectService;
import com.example.edu_project.service.post.BlogPostService;
import com.example.edu_project.vo.post.CollectItemVO;
import com.example.edu_project.vo.post.CollectResultVO;
import com.example.edu_project.vo.post.CollectStatusVO;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 收藏服务实现类
 */
@Service
@RequiredArgsConstructor
public class BlogCollectServiceImpl extends ServiceImpl<BlogCollectMapper, BlogCollect> implements BlogCollectService {

    private final BlogPostMapper blogPostMapper;
    private final SysUserMapper sysUserMapper;
    private final BlogPostTagMapper blogPostTagMapper;
    private final BlogTagMapper blogTagMapper;
    private final SocialPostMapper socialPostMapper;
    private final BlogPostService blogPostService;
    private final ApplicationEventPublisher eventPublisher;
    private final BlogCollectMapper blogCollectMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CollectResultVO toggleCollect(Long postId, Long userId) {
        socialPostMapper.lockPost(postId);
        BlogPost post = blogPostMapper.selectById(postId);
        if (post == null || !Integer.valueOf(1).equals(post.getStatus())) {
            throw new BusinessException(404, "文章不存在");
        }

        BlogCollect edge = blogCollectMapper.selectRawByUserAndPost(userId, postId);
        boolean enable = edge == null || Integer.valueOf(1).equals(edge.getIsDeleted());
        if (enable) {
            if (edge == null) {
                edge = new BlogCollect();
                edge.setUserId(userId);
                edge.setPostId(postId);
                save(edge);
            } else {
                blogCollectMapper.logicalRestoreById(edge.getId(), java.time.LocalDateTime.now());
            }
            blogPostService.incrementCollectCount(postId);
            eventPublisher.publishEvent(new CollectCreatedEvent(userId, post.getUserId(), postId, post.getTitle()));
        } else {
            blogCollectMapper.logicalDeleteById(edge.getId());
            blogPostService.decrementCollectCount(postId);
        }

        CollectResultVO result = new CollectResultVO();
        result.setAction(enable ? "collect" : "uncollect");
        result.setCollectCount(blogPostMapper.selectById(postId).getCollectCount());
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public CollectStatusVO checkCollectStatus(Long postId, Long userId) {
        CollectStatusVO status = new CollectStatusVO();
        if (userId == null) {
            status.setCollected(false);
            status.setCollectCount(0);
            return status;
        }

        // 使用自定义 SQL 绕过 @TableLogic，兼容 is_deleted = 0 和 NULL
        BlogCollect collect = blogCollectMapper.selectActiveByUserAndPost(userId, postId);
        status.setCollected(collect != null);

        BlogPost post = blogPostMapper.selectById(postId);
        status.setCollectCount(post != null && post.getCollectCount() != null ? post.getCollectCount() : 0);
        return status;
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<CollectItemVO> getMyCollections(Long userId, Integer page, Integer pageSize) {
        // 使用自定义 SQL 绕过 @TableLogic，兼容 is_deleted = 0 和 NULL 的历史数据
        long offset = (page - 1L) * pageSize;
        List<BlogCollect> records = pageSize > 0 ? blogCollectMapper.selectPageByUserId(userId, offset, pageSize) : List.of();
        Long total = blogCollectMapper.countByUserId(userId);

        Page<BlogCollect> collectResult = new Page<>(page, pageSize, total != null ? total : 0);
        collectResult.setRecords(records);

        // 如果没有收藏记录
        if (collectResult.getRecords().isEmpty()) {
            return new Page<>(page, pageSize, collectResult.getTotal());
        }

        // 获取所有相关文章ID
        List<Long> postIds = collectResult.getRecords().stream()
                .map(BlogCollect::getPostId)
                .collect(Collectors.toList());

        // 批量查询文章
        List<BlogPost> posts = blogPostMapper.selectBatchIds(postIds);
        // 过滤掉未发布和已删除的文章
        posts = posts.stream()
                .filter(p -> p.getStatus() != null && p.getStatus() == PostStatus.PUBLISHED.getValue())
                .filter(p -> p.getIsDeleted() == null || p.getIsDeleted() != 1)
                .collect(Collectors.toList());
        Map<Long, BlogPost> postMap = posts.stream()
                .collect(Collectors.toMap(BlogPost::getId, p -> p, (a, b) -> a));

        // 获取所有作者ID
        List<Long> userIds = posts.stream()
                .map(BlogPost::getUserId)
                .distinct()
                .collect(Collectors.toList());
        List<SysUser> users = sysUserMapper.selectBatchIds(userIds);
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
        IPage<CollectItemVO> resultPage = new Page<>(
                collectResult.getCurrent(),
                collectResult.getSize(),
                collectResult.getTotal()
        );

        List<CollectItemVO> items = collectResult.getRecords().stream()
                .map(collect -> {
                    CollectItemVO item = new CollectItemVO();
                    item.setCollectId(collect.getId());
                    item.setCollectTime(collect.getCreateTime());

                    BlogPost post = postMap.get(collect.getPostId());
                    if (post != null) {
                        item.setPostId(post.getId());
                        item.setTitle(post.getTitle());
                        item.setSummary(post.getSummary());
                        item.setCategory(post.getCategory());
                        item.setViewCount(post.getViewCount() != null ? post.getViewCount() : 0L);
                        item.setLikeCount(post.getLikeCount());
                        item.setCommentCount(post.getCommentCount());
                        item.setCollectCount(post.getCollectCount());

                        SysUser author = userMap.get(post.getUserId());
                        if (author != null) {
                            item.setAuthorNickname(author.getNickname());
                        }

                        item.setTags(postTagsMap.getOrDefault(post.getId(), List.of()));
                    } else {
                        item.setPostId(collect.getPostId());
                        item.setTitle("文章已删除");
                    }
                    return item;
                })
                .collect(Collectors.toList());

        resultPage.setRecords(items);
        return resultPage;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Boolean> checkCollectStatusBatch(List<Long> postIds, Long userId) {
        if (postIds == null || postIds.isEmpty()) {
            return List.of();
        }
        // 使用自定义 SQL 绕过 @TableLogic，兼容 is_deleted = 0 和 NULL 的历史数据
        List<Long> collectedPostIds = blogCollectMapper.selectActivePostIdsByUserAndPosts(userId, postIds);
        java.util.Set<Long> collectedSet = new java.util.HashSet<>(collectedPostIds);

        return postIds.stream()
                .map(collectedSet::contains)
                .collect(Collectors.toList());
    }
}
