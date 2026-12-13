package com.example.edu_project.service.post.impl;

import com.example.edu_project.mapper.BlogPostMapper;
import com.example.edu_project.service.post.PostInteractionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;

/**
 * 帖子交互服务实现 — 负责点赞、收藏、浏览计数
 */
@Slf4j
@Service
public class PostInteractionServiceImpl implements PostInteractionService {

    @Autowired
    private BlogPostMapper blogPostMapper;

    private record ViewKey(Long postId, String viewer) {}

    private final Cache<ViewKey, Boolean> recentViews = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(Duration.ofMinutes(1))
            .build();

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void incrementViewCount(Long postId, String userKey) {
        // A miss is computed once even for concurrent opens. Failed/hidden
        // writes return no value, so a later valid visit can still be counted.
        recentViews.get(new ViewKey(postId, userKey),
                key -> blogPostMapper.incrementViewCount(key.postId()) == 1 ? Boolean.TRUE : null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void incrementViewCount(Long postId) {
        blogPostMapper.incrementViewCount(postId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void incrementLikeCount(Long postId) {
        blogPostMapper.incrementLikeCount(postId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void decrementLikeCount(Long postId) {
        blogPostMapper.decrementLikeCount(postId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void incrementCommentCount(Long postId) {
        blogPostMapper.incrementCommentCount(postId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void decrementCommentCount(Long postId, int count) {
        blogPostMapper.decrementCommentCount(postId, count);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void incrementCollectCount(Long postId) {
        blogPostMapper.incrementCollectCount(postId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void decrementCollectCount(Long postId) {
        blogPostMapper.decrementCollectCount(postId);
    }
}
