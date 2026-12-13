package com.example.edu_project.service.circle.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.edu_project.common.enums.Visibility;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.CirclePost;
import com.example.edu_project.mapper.CircleBookmarkMapper;
import com.example.edu_project.mapper.CirclePostMapper;
import com.example.edu_project.service.circle.CircleBookmarkService;
import com.example.edu_project.service.circle.CircleQueryService;
import com.example.edu_project.vo.circle.CirclePostVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CircleBookmarkServiceImpl implements CircleBookmarkService {
    private final CircleBookmarkMapper bookmarks;
    private final CirclePostMapper posts;
    private final CircleVisibility visibility;
    private final CircleQueryService query;

    private LambdaQueryWrapper<CirclePost> scope(Long ownerId) {
        // 每次读取都重新检查关注关系。仅自己可见的动态不进入收藏。
        return visibility.visibleTo(ownerId).and(w -> w.isNull(CirclePost::getVisibility)
                .or().in(CirclePost::getVisibility, Visibility.PUBLIC.getValue(), Visibility.FOLLOWERS.getValue()));
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<CirclePostVO> page(Long ownerId, int pageNum, int pageSize) {
        Page<Long> page = new Page<>(pageNum, pageSize);
        List<Long> ids = bookmarks.visibleIds(page, ownerId, scope(ownerId));
        Page<CirclePostVO> result = new Page<>(pageNum, pageSize, page.getTotal());
        if (ids.isEmpty()) return result;

        // 先按可见收藏分页，再批量读取本页动态，复用动态流的用户、话题和转发投影，不增加浏览数。
        var byId = posts.selectList(scope(ownerId).in(CirclePost::getId, ids)).stream()
                .collect(Collectors.toMap(CirclePost::getId, Function.identity()));
        List<CirclePost> ordered = ids.stream().map(byId::get).filter(Objects::nonNull).toList();
        result.setRecords(query.convertToVOList(ordered, ownerId));
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Long> status(Long ownerId, List<Long> postIds) {
        var saved = new HashSet<>(bookmarks.visibleIds(new Page<>(1, postIds.size(), false),
                ownerId, scope(ownerId).in(CirclePost::getId, postIds)));
        return postIds.stream().distinct().filter(saved::contains).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void save(Long ownerId, Long postId) {
        // 与动态编辑和删除使用同一把数据库行锁。重复 PUT 不刷新排序，也不产生第二条记录。
        posts.lockPost(postId);
        if (!posts.exists(scope(ownerId).eq(CirclePost::getId, postId))) {
            throw new BusinessException(404, "动态不存在或不可收藏");
        }
        bookmarks.addIfAbsent(ownerId, postId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void remove(Long ownerId, Long postId) {
        // 只删除自己的关系，不查找、修改或暴露目标动态。
        bookmarks.remove(ownerId, postId);
    }
}
