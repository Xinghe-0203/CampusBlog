package com.example.edu_project.service.social.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.BlogFollow;
import com.example.edu_project.entity.SysUser;
import com.example.edu_project.event.FollowCreatedEvent;
import com.example.edu_project.mapper.BlogFollowMapper;
import com.example.edu_project.mapper.SysUserMapper;
import com.example.edu_project.service.social.FollowService;
import com.example.edu_project.utils.UserConverter;
import com.example.edu_project.vo.social.FollowStatusVO;
import com.example.edu_project.vo.user.UserVO;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/**
 * 关注服务实现类
 */
@RequiredArgsConstructor
@Service
public class FollowServiceImpl extends ServiceImpl<BlogFollowMapper, BlogFollow> implements FollowService {

    private final SysUserMapper sysUserMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FollowStatusVO follow(Long targetUserId, Long currentUserId) {
        return change(targetUserId, currentUserId, true);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public FollowStatusVO unfollow(Long targetUserId, Long currentUserId) {
        return change(targetUserId, currentUserId, false);
    }

    private FollowStatusVO change(Long target, Long actor, boolean desired) {
        if (actor == null) throw new BusinessException(401, "请先登录");
        if (target == null) throw new BusinessException(400, "目标用户ID不能为空");
        if (target.equals(actor)) throw new BusinessException(400, desired ? "不能关注自己" : "不能取消关注自己");

        // 在读取关系之前按固定顺序拿到两个计数行的写锁，持有至事务结束。
        baseMapper.lockUser(Math.min(target, actor));
        baseMapper.lockUser(Math.max(target, actor));
        SysUser user = requireUser(target);
        if (desired && Integer.valueOf(0).equals(user.getStatus())) {
            throw new BusinessException(400, "不能关注已停用的用户");
        }
        SysUser current = requireUser(actor);
        BlogFollow edge = baseMapper.selectRawByFollowerAndFollowing(actor, target);
        boolean active = edge != null && !Integer.valueOf(1).equals(edge.getIsDeleted());
        boolean changed = desired != active;
        if (changed) {
            if (desired) {
                if (edge == null) {
                    edge = new BlogFollow();
                    edge.setFollowerId(actor);
                    edge.setFollowingId(target);
                    baseMapper.insert(edge);
                } else {
                    baseMapper.logicalRestoreById(edge.getId(), java.time.LocalDateTime.now());
                }
                sysUserMapper.incrementFollowerCount(target);
                sysUserMapper.incrementFollowingCount(actor);
                // TransactionalEventListener 自己在提交后分发，不能等到 afterCommit 才发布事件。
                eventPublisher.publishEvent(new FollowCreatedEvent(actor, target));
            } else {
                baseMapper.logicalDeleteById(edge.getId());
                sysUserMapper.decrementFollowerCount(target);
                sysUserMapper.decrementFollowingCount(actor);
            }
        }
        FollowStatusVO result = new FollowStatusVO();
        result.setFollowing(desired);
        result.setAction(desired ? (changed ? "follow" : "already_following")
                                 : (changed ? "unfollow" : "not_following"));
        int delta = changed ? (desired ? 1 : -1) : 0;
        result.setFollowerCount(Math.max(0, Objects.requireNonNullElse(user.getFollowerCount(), 0) + delta));
        result.setFollowingCount(Math.max(0, Objects.requireNonNullElse(current.getFollowingCount(), 0) + delta));
        return result;
    }

    private SysUser requireUser(Long userId) {
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) throw new BusinessException(404, "用户不存在");
        return user;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isFollowing(Long targetUserId, Long currentUserId) {
        // 关系同时决定校友圈可见性。直接走唯一键查询，不缓存旧的授权判断。
        return currentUserId != null && targetUserId != null && baseMapper.exists(
                new LambdaQueryWrapper<BlogFollow>()
                        .eq(BlogFollow::getFollowerId, currentUserId)
                        .eq(BlogFollow::getFollowingId, targetUserId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserVO> getFollowers(Long userId) {
        requireUser(userId);
        return baseMapper.members(null, userId, true).stream().map(UserConverter::toUserVO).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserVO> getFollowing(Long userId) {
        requireUser(userId);
        return baseMapper.members(null, userId, false).stream().map(UserConverter::toUserVO).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public FollowCountsVO getCounts(Long userId) {
        SysUser user = requireUser(userId);
        FollowCountsVO counts = new FollowCountsVO();
        counts.setUserId(userId);
        counts.setFollowerCount(Objects.requireNonNullElse(user.getFollowerCount(), 0));
        counts.setFollowingCount(Objects.requireNonNullElse(user.getFollowingCount(), 0));
        return counts;
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<UserVO> getFollowers(Long userId, Integer page, Integer pageSize) {
        return members(userId, page, pageSize, true);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<UserVO> getFollowing(Long userId, Integer page, Integer pageSize) {
        return members(userId, page, pageSize, false);
    }

    private IPage<UserVO> members(Long userId, Integer page, Integer pageSize, boolean followers) {
        requireUser(userId);
        // 禁用账号在 SQL 中过滤，保证分页总数和结果来自同一集合。
        Page<SysUser> users = new Page<>(page, pageSize);
        users.setRecords(baseMapper.members(users, userId, followers));
        return users.convert(UserConverter::toUserVO);
    }
}
