package com.example.edu_project.service.social.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.edu_project.common.enums.ReportStatus;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.dto.social.HandleReportRequest;
import com.example.edu_project.dto.social.ReportRequest;
import com.example.edu_project.entity.BlogReport;
import com.example.edu_project.entity.SysUser;
import com.example.edu_project.mapper.BlogReportMapper;
import com.example.edu_project.mapper.SysUserMapper;
import com.example.edu_project.service.social.NotificationService;
import com.example.edu_project.service.social.ReportService;
import com.example.edu_project.utils.SecurityUtils;
import com.example.edu_project.utils.UserConverter;
import com.example.edu_project.vo.social.ReportVO;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 举报服务实现类
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportServiceImpl extends ServiceImpl<BlogReportMapper, BlogReport> implements ReportService {

    private final SysUserMapper sysUserMapper;
    private final NotificationService notificationService;
    private final ReportTargets targets;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createReport(ReportRequest request, Long reporterId) {
        if (reporterId == null) throw new BusinessException(401, "请先登录");
        if (request.getReason() == null || request.getReason().isBlank()) {
            throw new BusinessException(400, "举报原因不能为空");
        }
        if (request.getReason().length() > 500) {
            throw new BusinessException(400, "举报原因不能超过500字符");
        }

        String targetType = request.getTargetType();
        ReportTargets.Kind kind = ReportTargets.Kind.from(targetType);
        if (request.getTargetId() == null || request.getTargetId() <= 0) {
            throw new BusinessException(400, "无效的举报目标ID");
        }
        Long reportedUserId = targets.readableAuthor(kind, request.getTargetId(), reporterId);

        // 不能举报自己
        if (Objects.equals(reporterId, reportedUserId)) {
            throw new BusinessException(400, "不能举报自己");
        }

        // 检查是否存在非REJECTED状态的举报（PENDING或RESOLVED）
        LambdaQueryWrapper<BlogReport> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(BlogReport::getReporterId, reporterId)
               .eq(BlogReport::getTargetType, targetType)
               .eq(BlogReport::getTargetId, request.getTargetId())
               .ne(BlogReport::getStatus, ReportStatus.REJECTED.getValue());
        if (this.count(wrapper) > 0) {
            throw new BusinessException(400, "您已提交过该举报，请勿重复提交");
        }

        // 创建举报记录
        BlogReport report = new BlogReport();
        report.setReporterId(reporterId);
        report.setReportedUserId(reportedUserId);
        report.setTargetType(targetType);
        report.setTargetId(request.getTargetId());
        report.setReason(request.getReason().trim());
        report.setStatus(ReportStatus.PENDING.getValue());

        this.save(report);

        log.info("[AUDIT] 举报创建: reportId={}, reporterId={}, targetType={}, targetId={}",
                report.getId(), reporterId, targetType, request.getTargetId());
        return report.getId();
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<ReportVO> getMyReports(Integer page, Integer pageSize, Long reporterId) {
        Page<BlogReport> pageParam = new Page<>(page, pageSize);
        LambdaQueryWrapper<BlogReport> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(BlogReport::getReporterId, reporterId)
                .orderByDesc(BlogReport::getCreateTime, BlogReport::getId);

        IPage<BlogReport> reportPage = this.page(pageParam, wrapper);
        return convertToVOPage(reportPage);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<ReportVO> getPendingReports(Integer page, Integer pageSize) {
        // 管理员权限校验
        if (!SecurityUtils.isCurrentUserAdmin()) {
            throw new BusinessException(403, "需要管理员权限");
        }
        Page<BlogReport> pageParam = new Page<>(page, pageSize);
        LambdaQueryWrapper<BlogReport> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(BlogReport::getStatus, 0) // 待处理状态
                .orderByAsc(BlogReport::getCreateTime, BlogReport::getId); // 按时间正序，先举报先处理

        IPage<BlogReport> reportPage = this.page(pageParam, wrapper);
        return convertToVOPage(reportPage);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<ReportVO> getReportsByStatus(Integer page, Integer pageSize, Integer status) {
        if (!SecurityUtils.isCurrentUserAdmin()) {
            throw new BusinessException(403, "需要管理员权限");
        }
        Page<BlogReport> pageParam = new Page<>(page, pageSize);
        LambdaQueryWrapper<BlogReport> wrapper = new LambdaQueryWrapper<>();
        if (status != null) {
            wrapper.eq(BlogReport::getStatus, status);
        }
        wrapper.orderByAsc(BlogReport::getCreateTime, BlogReport::getId);

        IPage<BlogReport> reportPage = this.page(pageParam, wrapper);
        return convertToVOPage(reportPage);
    }

    @Override
    @Transactional(readOnly = true)
    public ReportVO getReportDetail(Long reportId) {
        // 管理员权限校验
        if (!SecurityUtils.isCurrentUserAdmin()) {
            throw new BusinessException(403, "需要管理员权限");
        }
        BlogReport report = this.getById(reportId);
        if (report == null) {
            throw new BusinessException(404, "举报记录不存在");
        }
        // 使用单条记录转换（复用batch逻辑以保证一致性）
        return convertSingleToVO(report, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void handleReport(Long reportId, HandleReportRequest request, Long handlerId) {
        if (!SecurityUtils.isCurrentUserAdmin() || !Objects.equals(SecurityUtils.getCurrentUserId(), handlerId)) {
            throw new BusinessException(403, "需要管理员权限");
        }
        if (request.getStatus() == null) {
            throw new BusinessException(400, "处理状态不能为空");
        }
        ReportStatus decision = ReportStatus.fromValue(request.getStatus());
        if (decision == null || decision.isPending()) {
            throw new BusinessException(400, "处理状态必须是1（已驳回）或2（已核实）");
        }
        if (request.getHandlerResult() != null && request.getHandlerResult().length() > 500) {
            throw new BusinessException(400, "处理结果说明不能超过500字符");
        }

        baseMapper.lockDecision(reportId);
        BlogReport report = baseMapper.decisionTarget(reportId);
        if (report == null) throw new BusinessException(404, "举报记录不存在");
        if (!Objects.equals(report.getStatus(), ReportStatus.PENDING.getValue())) {
            throw new BusinessException(400, "该举报已被处理");
        }

        // 状态、目标处置与通知为同一事务。原内容已不存在时仍可驳回，不可误处置同 ID 的其他目标。
        ReportTargets.Kind resolved = decision.isResolved() ? targets.resolve(report, handlerId) : null;
        int changed = baseMapper.update(null, new LambdaUpdateWrapper<BlogReport>()
                .eq(BlogReport::getId, reportId)
                .eq(BlogReport::getStatus, ReportStatus.PENDING.getValue())
                .set(BlogReport::getStatus, decision.getValue())
                .set(BlogReport::getHandlerId, handlerId)
                .set(BlogReport::getHandlerResult, request.getHandlerResult())
                .set(BlogReport::getHandleTime, LocalDateTime.now()));
        if (changed != 1) throw new BusinessException(409, "该举报已被处理，请刷新");

        String title = decision.isResolved() ? "举报已核实" : "举报已驳回";
        String explanation = request.getHandlerResult();
        if (explanation == null || explanation.isBlank()) explanation = title;
        notificationService.sendNotification("REPORT", title,
                "您提交的举报（ID: " + reportId + "）已处理，处理结果：" + explanation,
                handlerId, report.getReporterId(), report.getTargetType(), report.getTargetId());

        // 已删除的内容无法再次查询到作者。使用已核对的记录，不向作者透露举报人或反馈内容。
        if (resolved != null && !Objects.equals(report.getReportedUserId(), report.getReporterId())) {
            notificationService.sendNotification("REPORT", "内容处理通知",
                    "您的" + resolved.label + "因违反社区规定已被处理。",
                    handlerId, report.getReportedUserId(), report.getTargetType(), report.getTargetId());
        }
        log.info("[AUDIT] 举报处理: reportId={}, handlerId={}, status={}", reportId, handlerId, decision);
    }

    /**
     * 转换单条举报记录为VO（使用批量查询避免N+1问题）
     * @param report 举报记录
     * @param userMap 预加载的用户Map（可选，用于批量转换场景）
     */
    private ReportVO convertSingleToVO(BlogReport report, Map<Long, SysUser> userMap) {
        ReportVO vo = new ReportVO();
        vo.setId(report.getId());
        vo.setTargetType(report.getTargetType());
        vo.setTargetId(report.getTargetId());
        vo.setReason(report.getReason());
        vo.setStatus(report.getStatus());
        vo.setHandlerResult(report.getHandlerResult());
        vo.setHandleTime(report.getHandleTime());
        vo.setCreateTime(report.getCreateTime());

        // 如果没有传入userMap，则使用批量查询（避免N+1）
        if (userMap == null) {
            userMap = new HashMap<>();
            Set<Long> userIds = new HashSet<>();
            userIds.add(report.getReporterId());
            userIds.add(report.getReportedUserId());
            if (report.getHandlerId() != null) {
                userIds.add(report.getHandlerId());
            }
            List<SysUser> users = sysUserMapper.selectBatchIds(userIds);
            for (SysUser user : users) {
                userMap.put(user.getId(), user);
            }
        }

        // 设置举报人信息
        SysUser reporter = userMap.get(report.getReporterId());
        if (reporter != null) {
            vo.setReporter(UserConverter.toUserVO(reporter));
        }

        // 设置被举报用户信息
        SysUser reportedUser = userMap.get(report.getReportedUserId());
        if (reportedUser != null) {
            vo.setReportedUser(UserConverter.toUserVO(reportedUser));
        }

        // 设置处理人信息
        if (report.getHandlerId() != null) {
            vo.setHandlerId(report.getHandlerId());
            SysUser handler = userMap.get(report.getHandlerId());
            if (handler != null) {
                vo.setHandler(UserConverter.toUserVO(handler));
            }
        }

        return vo;
    }

    /**
     * 转换分页结果（优化：批量查询用户信息避免N+1）
     */
    private IPage<ReportVO> convertToVOPage(IPage<BlogReport> reportPage) {
        List<BlogReport> reports = reportPage.getRecords();
        if (reports.isEmpty()) {
            return new Page<>(reportPage.getCurrent(), reportPage.getSize(), reportPage.getTotal());
        }

        // 收集所有需要的用户ID（包括handler）
        Map<Long, SysUser> userMap = new HashMap<>();
        for (BlogReport report : reports) {
            userMap.put(report.getReporterId(), null);
            userMap.put(report.getReportedUserId(), null);
            if (report.getHandlerId() != null) {
                userMap.put(report.getHandlerId(), null);
            }
        }

        // 批量查询用户信息（一次查询替代N次）
        if (!userMap.isEmpty()) {
            List<SysUser> users = sysUserMapper.selectBatchIds(userMap.keySet());
            for (SysUser user : users) {
                userMap.put(user.getId(), user);
            }
        }

        // 转换为VO
        Page<ReportVO> result = new Page<>(reportPage.getCurrent(), reportPage.getSize(), reportPage.getTotal());
        result.setRecords(reports.stream()
                .map(report -> convertSingleToVO(report, userMap))
                .collect(java.util.stream.Collectors.toList()));

        return result;
    }
}
