package com.example.edu_project.service.content.impl;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.edu_project.entity.*;
import com.example.edu_project.mapper.*;
import com.example.edu_project.mapper.BlogTrendingMapper.RankedItem;
import com.example.edu_project.service.content.TrendingService;
import com.example.edu_project.vo.content.HotContentVO;
import com.example.edu_project.vo.content.HotPostVO;
import com.example.edu_project.vo.content.HotTagVO;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

/** Aggregate seven campus calendar days; only hydrate records on the requested page. */
@Service
@RequiredArgsConstructor
public class TrendingServiceImpl implements TrendingService {
    private static final ZoneId CAMPUS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int WINDOW_DAYS = 7;
    private static final int BATCH = 150; // six bind parameters per row, including older SQLite builds

    private final BlogTrendingMapper trends;
    private final BlogPostMapper posts;
    private final BlogPostTagMapper tags;
    private final CirclePostMapper circles;
    private final SysUserMapper users;
    private final TopicMapper topics;

    @Override
    @Transactional(readOnly = true)
    public IPage<HotPostVO> getHotPosts(int pageNum, int pageSize) {
        LocalDate end = LocalDate.now(CAMPUS_ZONE).plusDays(1);
        return trends.selectHotPosts(new Page<>(pageNum, pageSize), end.minusDays(WINDOW_DAYS), end);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<HotContentVO> getHotContent(int pageNum, int pageSize) {
        LocalDate end = LocalDate.now(CAMPUS_ZONE).plusDays(1);
        Page<RankedItem> ranked = trends.selectRanks(new Page<>(pageNum, pageSize), end.minusDays(WINDOW_DAYS), end);
        Page<HotContentVO> result = new Page<>(pageNum, pageSize, ranked.getTotal());
        if (ranked.getRecords().isEmpty()) return result;

        Map<Integer, List<Long>> ids = ranked.getRecords().stream().collect(Collectors.groupingBy(
                RankedItem::getKind, Collectors.mapping(RankedItem::getId, Collectors.toList())));
        Map<Long, HotContentVO> articles = articles(ids.getOrDefault(0, List.of()));
        Map<Long, HotContentVO> messages = messages(ids.getOrDefault(1, List.of()));
        List<HotContentVO> rows = new ArrayList<>();
        for (RankedItem rank : ranked.getRecords()) {
            HotContentVO vo = (rank.getKind() == 0 ? articles : messages).get(rank.getId());
            if (vo == null) continue;
            vo.setType(rank.getKind());
            vo.setScore(rank.getScore());
            vo.setViewCount(Objects.requireNonNullElse(rank.getViewCount(), 0L));
            vo.setLikeCount(Objects.requireNonNullElse(rank.getLikeCount(), 0).longValue());
            vo.setCommentCount(Objects.requireNonNullElse(rank.getCommentCount(), 0).longValue());
            rows.add(vo);
        }
        attachAuthors(rows);
        result.setRecords(rows);
        return result;
    }

    private Map<Long, HotContentVO> articles(List<Long> ids) {
        Map<Long, HotContentVO> result = new HashMap<>();
        if (ids.isEmpty()) return result;
        for (BlogPost post : posts.selectList(new LambdaQueryWrapper<BlogPost>()
                .select(BlogPost::getId, BlogPost::getTitle, BlogPost::getSummary, BlogPost::getUserId,
                        BlogPost::getShareCount, BlogPost::getCreateTime)
                .in(BlogPost::getId, ids).eq(BlogPost::getStatus, 1))) {
            HotContentVO vo = new HotContentVO();
            vo.setId(post.getId());
            vo.setTitle(post.getTitle());
            vo.setContent(post.getSummary());
            vo.setUserId(post.getUserId());
            vo.setShareCount(Objects.requireNonNullElse(post.getShareCount(), 0).longValue());
            vo.setImages(List.of());
            vo.setTags(new ArrayList<>());
            vo.setTopics(List.of());
            vo.setCreateTime(post.getCreateTime());
            result.put(vo.getId(), vo);
        }
        for (var tag : tags.selectActiveTags(ids)) {
            HotContentVO row = result.get(tag.postId());
            if (row != null) row.getTags().add(tag.name());
        }
        return result;
    }

    private Map<Long, HotContentVO> messages(List<Long> ids) {
        Map<Long, HotContentVO> result = new HashMap<>();
        if (ids.isEmpty()) return result;
        List<CirclePost> visible = circles.selectList(new LambdaQueryWrapper<CirclePost>()
                .in(CirclePost::getId, ids).eq(CirclePost::getVisibility, 0).eq(CirclePost::getStatus, 1));
        Set<Long> allTopics = new HashSet<>();
        for (CirclePost post : visible) if (post.getTopicIds() != null) allTopics.addAll(post.getTopicIds());
        Map<Long, String> names = allTopics.isEmpty() ? Map.of() : topics.selectList(new LambdaQueryWrapper<Topic>()
                .select(Topic::getId, Topic::getName).in(Topic::getId, allTopics).eq(Topic::getStatus, 1))
                .stream().collect(Collectors.toMap(Topic::getId, Topic::getName));
        for (CirclePost post : visible) {
            HotContentVO vo = new HotContentVO();
            vo.setId(post.getId());
            vo.setTitle("");
            vo.setContent(post.getContent());
            vo.setUserId(post.getUserId());
            vo.setShareCount(Objects.requireNonNullElse(post.getRepostCount(), 0).longValue());
            vo.setImages(strings(post.getImageUrls()));
            vo.setTags(strings(post.getTags()));
            vo.setTopics(post.getTopicIds() == null ? List.of() : post.getTopicIds().stream()
                    .filter(Objects::nonNull).map(names::get).filter(Objects::nonNull).toList());
            vo.setCreateTime(post.getCreateTime());
            result.put(vo.getId(), vo);
        }
        return result;
    }

    private List<String> strings(String json) {
        return JSONUtil.isTypeJSONArray(json) ? JSONUtil.toList(json, String.class) : List.of();
    }

    private void attachAuthors(List<HotContentVO> rows) {
        if (rows.isEmpty()) return;
        List<Long> ids = rows.stream().map(HotContentVO::getUserId).distinct().toList();
        Map<Long, SysUser> authors = users.selectList(new LambdaQueryWrapper<SysUser>()
                .select(SysUser::getId, SysUser::getUsername, SysUser::getNickname, SysUser::getAvatar)
                .in(SysUser::getId, ids)).stream().collect(Collectors.toMap(SysUser::getId, u -> u));
        for (HotContentVO row : rows) {
            SysUser author = authors.get(row.getUserId());
            if (author == null) continue;
            row.setUsername(author.getUsername());
            row.setNickname(author.getNickname());
            row.setAvatar(author.getAvatar());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<HotTagVO> getHotTags() {
        List<HotTagVO> tags = trends.selectHotTags();
        return new Page<HotTagVO>(1, 20, tags.size()).setRecords(tags);
    }

    private LambdaQueryWrapper<BlogPost> counters() {
        return new LambdaQueryWrapper<BlogPost>().eq(BlogPost::getStatus, 1)
                .select(BlogPost::getId, BlogPost::getViewCount, BlogPost::getLikeCount,
                        BlogPost::getCommentCount, BlogPost::getShareCount);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updatePostTrending(Long postId) {
        BlogPost post = posts.selectOne(counters().eq(BlogPost::getId, postId));
        if (post != null) trends.upsertBatch(List.of(snapshot(post, LocalDate.now(CAMPUS_ZONE))));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Scheduled(cron = "0 0 0 * * ?", zone = "Asia/Shanghai")
    public void scheduledUpdateAllTrending() {
        LocalDate today = LocalDate.now(CAMPUS_ZONE);
        long lastId = 0;
        while (true) {
            List<BlogPost> batch = posts.selectList(counters().gt(BlogPost::getId, lastId)
                    .orderByAsc(BlogPost::getId).last("LIMIT " + BATCH));
            if (batch.isEmpty()) break;
            trends.upsertBatch(batch.stream().map(p -> snapshot(p, today)).toList());
            if (batch.size() < BATCH) break;
            lastId = batch.getLast().getId();
        }
        topics.recalculateAllTrendingScore();
        topics.recalculateAllPostCount();
    }

    private BlogTrending snapshot(BlogPost post, LocalDate day) {
        BlogTrending row = new BlogTrending();
        row.setPostId(post.getId());
        long views = Objects.requireNonNullElse(post.getViewCount(), 0L);
        row.setViewCount((int) Math.min(Integer.MAX_VALUE, views));
        row.setLikeCount(Objects.requireNonNullElse(post.getLikeCount(), 0));
        row.setCommentCount(Objects.requireNonNullElse(post.getCommentCount(), 0));
        row.setScore(views + row.getLikeCount() * 5.0 + row.getCommentCount() * 10.0
                + Objects.requireNonNullElse(post.getShareCount(), 0) * 8.0);
        row.setStatDate(day);
        return row;
    }
}
