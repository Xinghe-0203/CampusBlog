package com.example.edu_project.service.social.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.dto.social.CommentCreateRequest;
import com.example.edu_project.entity.BlogComment;
import com.example.edu_project.entity.BlogPost;
import com.example.edu_project.entity.SysUser;
import com.example.edu_project.event.CommentCreatedEvent;
import com.example.edu_project.mapper.BlogCommentMapper;
import com.example.edu_project.mapper.SocialPostMapper;
import com.example.edu_project.mapper.BlogPostMapper;
import com.example.edu_project.mapper.SysUserMapper;
import com.example.edu_project.service.social.BlogCommentService;
import com.example.edu_project.service.post.BlogPostService;
import com.example.edu_project.service.content.TrendingService;
import com.example.edu_project.utils.HtmlSanitizer;
import com.example.edu_project.utils.SecurityUtils;
import com.example.edu_project.vo.post.CommentVO;
import com.example.edu_project.vo.post.CommentWithPostVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 评论服务实现类
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BlogCommentServiceImpl extends ServiceImpl<BlogCommentMapper, BlogComment> implements BlogCommentService {

    private final SocialPostMapper socialPostMapper;
    private final BlogPostService blogPostService;
    private final SysUserMapper sysUserMapper;
    private final HtmlSanitizer htmlSanitizer;
    private final ApplicationEventPublisher eventPublisher;
    private final TrendingService trendingService;
    private final BlogPostMapper blogPostMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createComment(CommentCreateRequest request, Long userId) {
        socialPostMapper.lockPost(request.getPostId());
        BlogPost post = blogPostService.getById(request.getPostId());
        if (post == null) {
            throw new BusinessException(404, "文章不存在");
        }
        if (post.getStatus() == null || post.getStatus() != 1) {
            throw new BusinessException(404, "文章不存在");
        }

        Long recipient = post.getUserId();
        if (request.getParentId() != null) {
            BlogComment parentComment = this.getById(request.getParentId());
            if (parentComment == null) {
                throw new BusinessException(404, "父评论不存在");
            }
            recipient = parentComment.getUserId();
            if (!Objects.equals(request.getPostId(), parentComment.getPostId())) {
                throw new BusinessException(400, "父评论不属于该文章");
            }
        }

        // 创建评论
        String content = request.getContent();
        if (content == null || content.trim().isEmpty()) {
            throw new BusinessException(400, "评论内容不能为空");
        }
        if (content.length() > 2000) {
            throw new BusinessException(400, "评论内容不能超过2000字符");
        }
        // XSS 防护：评论使用严格策略，只保留纯文本，移除所有 HTML 标签
        String sanitizedContent = htmlSanitizer.sanitizePlainText(content);
        if (sanitizedContent == null || sanitizedContent.isBlank()) {
            throw new BusinessException(400, "评论内容不能为空");
        }

        BlogComment comment = new BlogComment();
        comment.setPostId(request.getPostId());
        comment.setUserId(userId);
        comment.setParentId(request.getParentId());
        comment.setContent(sanitizedContent);
        this.save(comment);

        // 更新文章评论数
        blogPostService.incrementCommentCount(request.getPostId());
        // 更新热门趋势数据
        trendingService.updatePostTrending(request.getPostId());

        // 发布评论创建事件，事务提交后异步发送通知
        eventPublisher.publishEvent(new CommentCreatedEvent(comment.getId(), userId, recipient,
                request.getPostId(), sanitizedContent, request.getParentId() != null));

        log.info("评论创建成功: commentId={}, postId={}, userId={}", comment.getId(), request.getPostId(), userId);
        return comment.getId();
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<CommentVO> getCommentsByPostId(Long postId, Integer pageNum, Integer pageSize) {
        // 先检查文章是否存在且已发布
        BlogPost post = blogPostService.getById(postId);
        if (post == null) {
            throw new BusinessException(404, "文章不存在");
        }
        // 只有已发布的文章才能查看评论
        if (post.getStatus() == null || post.getStatus() != 1) {
            throw new BusinessException(403, "文章未发布或已下架");
        }

        // 按根评论分页，整批取出该页的每层回复，避免跨页时孤立回复消失。
        IPage<BlogComment> commentPage = page(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<BlogComment>()
                        .eq(BlogComment::getPostId, postId)
                        .isNull(BlogComment::getParentId)
                        .orderByDesc(BlogComment::getCreateTime, BlogComment::getId));
        List<BlogComment> comments = new ArrayList<>(commentPage.getRecords());
        if (comments.isEmpty()) return new Page<>(pageNum, pageSize, commentPage.getTotal());
        List<Long> parents = comments.stream().map(BlogComment::getId).toList();
        while (!parents.isEmpty()) {
            List<BlogComment> level = new ArrayList<>();
            for (int i = 0; i < parents.size(); i += 400) {
                level.addAll(list(new LambdaQueryWrapper<BlogComment>()
                        .eq(BlogComment::getPostId, postId)
                        .in(BlogComment::getParentId, parents.subList(i, Math.min(i + 400, parents.size())))
                        .orderByAsc(BlogComment::getCreateTime, BlogComment::getId)));
            }
            comments.addAll(level);
            parents = level.stream().map(BlogComment::getId).toList();
        }

        // 获取所有评论者用户ID
        List<Long> userIds = comments.stream()
                .map(BlogComment::getUserId)
                .distinct()
                .collect(Collectors.toList());
        List<SysUser> users = new ArrayList<>();
        for (int i = 0; i < userIds.size(); i += 400) {
            users.addAll(sysUserMapper.selectBatchIds(userIds.subList(i, Math.min(i + 400, userIds.size()))));
        }
        Map<Long, SysUser> userMap = users.stream()
                .collect(Collectors.toMap(SysUser::getId, u -> u, (a, b) -> a));

        // 先将评论列表转为 Map，ID -> Comment，用于 O(1) 查找父评论
        Map<Long, BlogComment> commentMapById = comments.stream()
                .collect(Collectors.toMap(BlogComment::getId, c -> c));

        // 转换为VO
        List<CommentVO> commentVOs = comments.stream()
                .map(comment -> {
                    CommentVO vo = new CommentVO();
                    BeanUtils.copyProperties(comment, vo);
                    SysUser user = userMap.get(comment.getUserId());
                    if (user != null) {
                        vo.setNickname(user.getNickname());
                        vo.setUsername(user.getUsername());
                        vo.setUserAvatar(user.getAvatar());
                    }
                    // 如果是回复，使用 Map O(1) 查找父评论
                    if (comment.getParentId() != null) {
                        BlogComment parentComment = commentMapById.get(comment.getParentId());
                        if (parentComment != null) {
                            SysUser parentUser = userMap.get(parentComment.getUserId());
                            if (parentUser != null) {
                                vo.setReplyToNickname(parentUser.getNickname());
                            }
                        }
                    }
                    vo.setReplies(new ArrayList<>());
                    return vo;
                })
                .collect(Collectors.toList());

        // 构建树形结构
        Map<Long, CommentVO> voMap = commentVOs.stream()
                .collect(Collectors.toMap(CommentVO::getId, c -> c));

        List<CommentVO> rootComments = new ArrayList<>();
        for (CommentVO vo : commentVOs) {
            if (vo.getParentId() == null) {
                rootComments.add(vo);
            } else {
                CommentVO parent = voMap.get(vo.getParentId());
                if (parent != null) {
                    parent.getReplies().add(vo);
                }
            }
        }

        IPage<CommentVO> result = new Page<>(commentPage.getCurrent(), commentPage.getSize(), commentPage.getTotal());
        result.setRecords(rootComments);
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public CommentVO getCommentById(Long commentId) {
        BlogComment comment = this.getById(commentId);
        if (comment == null) {
            throw new BusinessException(404, "评论不存在");
        }
        BlogPost post = blogPostMapper.selectById(comment.getPostId());
        if (post == null || !Integer.valueOf(1).equals(post.getStatus())) {
            throw new BusinessException(404, "评论不存在");
        }
        CommentVO vo = new CommentVO();
        BeanUtils.copyProperties(comment, vo);
        SysUser user = sysUserMapper.selectById(comment.getUserId());
        if (user != null) {
            vo.setNickname(user.getNickname());
            vo.setUsername(user.getUsername());
            vo.setUserAvatar(user.getAvatar());
        }
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteComment(Long commentId, Long userId) {
        removeThread(commentId, userId, false);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void adminDeleteComment(Long commentId, Long adminId) {
        removeThread(commentId, adminId, true);
    }

    private void removeThread(Long commentId, Long actorId, boolean admin) {
        socialPostMapper.lockForComment(commentId);
        BlogComment comment = getById(commentId);
        if (comment == null) throw new BusinessException(404, "评论不存在");
        if (!admin && !Objects.equals(actorId, comment.getUserId()) && !SecurityUtils.isCurrentUserAdmin()) {
            throw new BusinessException(403, "无权删除此评论");
        }
        List<BlogComment> replies = list(new LambdaQueryWrapper<BlogComment>()
                .select(BlogComment::getId, BlogComment::getParentId)
                .eq(BlogComment::getPostId, comment.getPostId())
                .isNotNull(BlogComment::getParentId));
        Map<Long, List<Long>> children = replies.stream().collect(Collectors.groupingBy(
                BlogComment::getParentId, Collectors.mapping(BlogComment::getId, Collectors.toList())));
        Set<Long> visited = new LinkedHashSet<>();
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(commentId);
        while (!queue.isEmpty()) {
            Long id = queue.removeFirst();
            if (visited.add(id)) queue.addAll(children.getOrDefault(id, List.of()));
        }
        List<Long> ids = new ArrayList<>(visited);
        int removed = 0;
        for (int i = 0; i < ids.size(); i += 400) {
            removed += baseMapper.deleteByIds(ids.subList(i, Math.min(i + 400, ids.size())));
        }
        if (removed > 0) {
            blogPostService.decrementCommentCount(comment.getPostId(), removed);
            trendingService.updatePostTrending(comment.getPostId());
        }
        log.info("[AUDIT] 评论删除: commentId={}, actorId={}, admin={}, deletedCount={}",
                commentId, actorId, admin, removed);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<CommentWithPostVO> getAllComments(Integer page, Integer pageSize) {
        Page<BlogComment> commentPage = new Page<>(page, pageSize);

        LambdaQueryWrapper<BlogComment> wrapper = new LambdaQueryWrapper<>();
        wrapper.orderByDesc(BlogComment::getCreateTime, BlogComment::getId);

        IPage<BlogComment> commentResult = this.page(commentPage, wrapper);

        return buildCommentWithPostVOPage(commentResult, page, pageSize);
    }

    private IPage<CommentWithPostVO> buildCommentWithPostVOPage(IPage<BlogComment> commentResult, Integer page, Integer pageSize) {
        if (commentResult.getRecords().isEmpty()) {
            return new Page<>(page, pageSize, commentResult.getTotal());
        }

        List<Long> postIds = commentResult.getRecords().stream()
                .map(BlogComment::getPostId)
                .distinct()
                .collect(Collectors.toList());

        List<BlogPost> posts = blogPostMapper.selectBatchIds(postIds);
        Map<Long, BlogPost> postMap = posts.stream()
                .collect(Collectors.toMap(BlogPost::getId, p -> p, (a, b) -> a));

        IPage<CommentWithPostVO> resultPage = new Page<>(
                commentResult.getCurrent(),
                commentResult.getSize(),
                commentResult.getTotal()
        );

        List<CommentWithPostVO> items = commentResult.getRecords().stream()
                .map(comment -> {
                    CommentWithPostVO item = new CommentWithPostVO();
                    item.setId(comment.getId());
                    item.setPostId(comment.getPostId());
                    item.setParentId(comment.getParentId());
                    item.setContent(comment.getContent());
                    item.setCreateTime(comment.getCreateTime());

                    BlogPost post = postMap.get(comment.getPostId());
                    if (post != null) {
                        item.setPostTitle(post.getTitle());
                    }
                    return item;
                })
                .collect(Collectors.toList());

        resultPage.setRecords(items);
        return resultPage;
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<CommentWithPostVO> getMyComments(Long userId, Integer page, Integer pageSize) {
        Page<BlogComment> commentPage = new Page<>(page, pageSize);

        LambdaQueryWrapper<BlogComment> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(BlogComment::getUserId, userId)
                .orderByDesc(BlogComment::getCreateTime, BlogComment::getId);

        IPage<BlogComment> commentResult = this.page(commentPage, wrapper);

        return buildCommentWithPostVOPage(commentResult, page, pageSize);
    }
}
