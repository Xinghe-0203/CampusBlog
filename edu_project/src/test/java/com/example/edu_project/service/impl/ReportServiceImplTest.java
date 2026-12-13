package com.example.edu_project.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.edu_project.entity.BlogFollow;
import com.example.edu_project.entity.BlogNotification;
import com.example.edu_project.entity.CirclePost;
import com.example.edu_project.mapper.BlogFollowMapper;
import com.example.edu_project.mapper.BlogNotificationMapper;
import com.example.edu_project.mapper.CirclePostMapper;
import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.dto.social.HandleReportRequest;
import com.example.edu_project.dto.social.ReportRequest;
import com.example.edu_project.entity.BlogPost;
import com.example.edu_project.entity.BlogReport;
import com.example.edu_project.entity.SysUser;
import com.example.edu_project.mapper.BlogPostMapper;
import com.example.edu_project.mapper.BlogReportMapper;
import com.example.edu_project.mapper.SysUserMapper;
import com.example.edu_project.service.social.ReportService;
import com.example.edu_project.utils.UserContext;
import com.example.edu_project.vo.social.ReportVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ReportServiceImpl 单元测试
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ReportServiceImplTest {

    @Autowired
    private ReportService reportService;

    @Autowired
    private BlogReportMapper blogReportMapper;

    @Autowired
    private BlogPostMapper blogPostMapper;

    @Autowired
    private SysUserMapper sysUserMapper;

    @Autowired private CirclePostMapper circlePosts;
    @Autowired private BlogFollowMapper follows;
    @Autowired private BlogNotificationMapper notifications;

    private SysUser reporter;
    private SysUser postAuthor;
    private SysUser admin;
    private BlogPost testPost;

    @BeforeEach
    void setUp() {
        blogReportMapper.delete(null);
        blogPostMapper.delete(null);
        sysUserMapper.delete(null);
        SecurityContextHolder.clearContext();

        reporter = new SysUser();
        reporter.setUsername("reporter");
        reporter.setPassword("password");
        reporter.setRole("user");
        reporter.setStatus(1);
        sysUserMapper.insert(reporter);

        postAuthor = new SysUser();
        postAuthor.setUsername("postauthor");
        postAuthor.setPassword("password");
        postAuthor.setRole("user");
        postAuthor.setStatus(1);
        sysUserMapper.insert(postAuthor);

        admin = new SysUser();
        admin.setUsername("admin");
        admin.setPassword("password");
        admin.setRole("admin");
        admin.setStatus(1);
        sysUserMapper.insert(admin);

        testPost = new BlogPost();
        testPost.setUserId(postAuthor.getId());
        testPost.setTitle("测试文章");
        testPost.setContent("测试内容");
        testPost.setStatus(1);
        blogPostMapper.insert(testPost);
    }

    @AfterEach
    void clearIdentity() {
        SecurityContextHolder.clearContext();
    }

    private void setUpAdminContext() {
        UserContext ctx = new UserContext(admin.getId(), "admin");
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(ctx, null, Collections.emptyList());
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private ReportRequest createReportRequest(String targetType, Long targetId, String reason) {
        ReportRequest req = new ReportRequest();
        req.setTargetType(targetType);
        req.setTargetId(targetId);
        req.setReason(reason);
        return req;
    }

    @Test
    @DisplayName("创建举报成功")
    void createReport_Success() {
        ReportRequest req = createReportRequest("post", testPost.getId(), "违规内容");
        Long reportId = reportService.createReport(req, reporter.getId());

        assertNotNull(reportId);
        BlogReport saved = blogReportMapper.selectById(reportId);
        assertEquals(0, saved.getStatus()); // 待处理
    }

    @Test
    @DisplayName("创建举报 - 原因为空抛400")
    void createReport_EmptyReason_ThrowsException() {
        ReportRequest req = createReportRequest("post", testPost.getId(), "");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> reportService.createReport(req, reporter.getId()));
        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("创建举报 - 无效目标类型抛400")
    void createReport_InvalidTargetType_ThrowsException() {
        ReportRequest req = createReportRequest("invalid", testPost.getId(), "违规");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> reportService.createReport(req, reporter.getId()));
        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("创建举报 - 目标不存在抛404")
    void createReport_TargetNotFound_ThrowsException() {
        ReportRequest req = createReportRequest("post", 99999L, "违规");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> reportService.createReport(req, reporter.getId()));
        assertEquals(404, ex.getCode());
    }

    @Test
    @DisplayName("创建举报 - 不能举报自己")
    void createReport_SelfReport_ThrowsException() {
        // postAuthor 举报自己的文章
        ReportRequest req = createReportRequest("post", testPost.getId(), "违规");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> reportService.createReport(req, postAuthor.getId()));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("不能举报自己"));
    }

    @Test
    @DisplayName("创建举报 - 重复举报抛400")
    void createReport_Duplicate_ThrowsException() {
        ReportRequest req = createReportRequest("post", testPost.getId(), "违规");
        reportService.createReport(req, reporter.getId());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> reportService.createReport(req, reporter.getId()));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("重复提交"));
    }

    @Test
    @DisplayName("获取我的举报列表")
    void getMyReports_Success() {
        ReportRequest req = createReportRequest("post", testPost.getId(), "违规");
        reportService.createReport(req, reporter.getId());

        IPage<ReportVO> page = reportService.getMyReports(1, 10, reporter.getId());
        assertNotNull(page);
        assertEquals(1, page.getTotal());
    }

    @Test
    @DisplayName("获取待处理举报列表 - 管理员")
    void getPendingReports_Admin_Success() {
        ReportRequest req = createReportRequest("post", testPost.getId(), "违规");
        reportService.createReport(req, reporter.getId());

        setUpAdminContext();
        IPage<ReportVO> page = reportService.getPendingReports(1, 10);
        assertNotNull(page);
        assertEquals(1, page.getTotal());
    }

    @Test
    @DisplayName("获取待处理举报列表 - 非管理员抛403")
    void getPendingReports_NotAdmin_ThrowsException() {
        UserContext ctx = new UserContext(reporter.getId(), "user");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(ctx, null, Collections.emptyList()));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> reportService.getPendingReports(1, 10));
        assertEquals(403, ex.getCode());
    }

    @Test
    @DisplayName("处理举报 - 驳回")
    void handleReport_Reject_Success() {
        ReportRequest req = createReportRequest("post", testPost.getId(), "违规");
        Long reportId = reportService.createReport(req, reporter.getId());

        setUpAdminContext();
        HandleReportRequest handleReq = new HandleReportRequest();
        handleReq.setStatus(1); // 已驳回
        handleReq.setHandlerResult("不构成违规");
        reportService.handleReport(reportId, handleReq, admin.getId());

        BlogReport updated = blogReportMapper.selectById(reportId);
        assertEquals(1, updated.getStatus());
    }

    @Test
    @DisplayName("处理举报 - 核实")
    void handleReport_Resolve_Success() {
        ReportRequest req = createReportRequest("post", testPost.getId(), "违规");
        Long reportId = reportService.createReport(req, reporter.getId());

        setUpAdminContext();
        HandleReportRequest handleReq = new HandleReportRequest();
        handleReq.setStatus(2); // 已核实
        handleReq.setHandlerResult("确认违规");
        reportService.handleReport(reportId, handleReq, admin.getId());

        BlogReport updated = blogReportMapper.selectById(reportId);
        assertEquals(2, updated.getStatus());
        assertNotNull(updated.getHandleTime());
    }

    @Test
    @DisplayName("处理举报 - 已处理的举报不能重复处理")
    void handleReport_AlreadyHandled_ThrowsException() {
        ReportRequest req = createReportRequest("post", testPost.getId(), "违规");
        Long reportId = reportService.createReport(req, reporter.getId());

        setUpAdminContext();
        HandleReportRequest handleReq = new HandleReportRequest();
        handleReq.setStatus(1);
        reportService.handleReport(reportId, handleReq, admin.getId());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> reportService.handleReport(reportId, handleReq, admin.getId()));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("已被处理"));
    }

    @Test
    @DisplayName("处理举报 - 不存在的举报抛404")
    void handleReport_NotFound_ThrowsException() {
        setUpAdminContext();
        HandleReportRequest handleReq = new HandleReportRequest();
        handleReq.setStatus(1);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> reportService.handleReport(99999L, handleReq, admin.getId()));
        assertEquals(404, ex.getCode());
    }

    // 故意让两张表使用同一个主键。作者也不同，防止串到文章作者。
    private CirclePost circle(int visibility) {
        CirclePost circle = new CirclePost();
        circle.setId(testPost.getId());
        circle.setContent("动态正文");
        circle.setUserId(postAuthor.getId());
        circle.setStatus(1);
        circle.setVisibility(visibility);
        circlePosts.insert(circle);
        testPost.setUserId(admin.getId());
        blogPostMapper.updateById(testPost);
        return circle;
    }

    private ReportRequest circleRequest() {
        return createReportRequest("circle_post", testPost.getId(), "动态违规");
    }

    private HandleReportRequest decision(int status) {
        HandleReportRequest request = new HandleReportRequest();
        request.setStatus(status);
        request.setHandlerResult("审核反馈");
        return request;
    }

    @Test
    void sameIdTargetsAreIndependentAndOnlyResolvedDynamicIsRemoved() {
        CirclePost circle = circle(0);
        Long id = reportService.createReport(circleRequest(), reporter.getId());
        Long articleId = reportService.createReport(
                createReportRequest("post", testPost.getId(), "文章违规"), reporter.getId());
        assertEquals(postAuthor.getId(), blogReportMapper.selectById(id).getReportedUserId());
        assertEquals(admin.getId(), blogReportMapper.selectById(articleId).getReportedUserId());
        assertEquals(0L, circlePosts.selectById(circle.getId()).getViewCount());
        assertEquals(2, reportService.getMyReports(1, 10, reporter.getId()).getTotal());

        setUpAdminContext();
        assertEquals("circle_post", reportService.getReportDetail(id).getTargetType());
        reportService.handleReport(id, decision(2), admin.getId());
        assertNull(circlePosts.selectById(circle.getId()));
        assertNotNull(blogPostMapper.selectById(testPost.getId()));
        assertEquals(0, blogReportMapper.selectById(articleId).getStatus());
        assertEquals(2, blogReportMapper.selectById(id).getStatus());
        assertEquals(1, sysUserMapper.selectById(postAuthor.getId()).getStatus());

        var messages = notifications.selectList(new LambdaQueryWrapper<BlogNotification>()
                .eq(BlogNotification::getType, "REPORT")
                .eq(BlogNotification::getTargetType, "circle_post")
                .eq(BlogNotification::getTargetId, circle.getId()));
        assertEquals(2, messages.size());
        assertTrue(messages.stream().anyMatch(n -> reporter.getId().equals(n.getToUserId())
                && n.getContent().contains("审核反馈")));
        assertTrue(messages.stream().anyMatch(n -> postAuthor.getId().equals(n.getToUserId())
                && n.getContent().contains("动态") && !n.getContent().contains("审核反馈")));
    }

    @Test
    void noDynamicDoesNotFallBackToAnArticle() {
        assertEquals(404, assertThrows(BusinessException.class,
                () -> reportService.createReport(circleRequest(), reporter.getId())).getCode());
        assertNotNull(blogPostMapper.selectById(testPost.getId()));
    }

    @Test
    void followersOnlyRequiresALiveRelationship() {
        circle(1);
        assertEquals(403, assertThrows(BusinessException.class,
                () -> reportService.createReport(circleRequest(), reporter.getId())).getCode());
        BlogFollow follow = new BlogFollow();
        follow.setFollowerId(reporter.getId());
        follow.setFollowingId(postAuthor.getId());
        follows.insert(follow);
        assertNotNull(reportService.createReport(circleRequest(), reporter.getId()));
        assertEquals(400, assertThrows(BusinessException.class,
                () -> reportService.createReport(circleRequest(), reporter.getId())).getCode());
    }

    @Test
    void privateHiddenDeletedAndOwnDynamicAreNotReportable() {
        CirclePost post = circle(2);
        assertEquals(403, assertThrows(BusinessException.class,
                () -> reportService.createReport(circleRequest(), reporter.getId())).getCode());
        assertEquals(400, assertThrows(BusinessException.class,
                () -> reportService.createReport(circleRequest(), postAuthor.getId())).getCode());
        post.setStatus(0);
        circlePosts.updateById(post);
        assertEquals(404, assertThrows(BusinessException.class,
                () -> reportService.createReport(circleRequest(), reporter.getId())).getCode());
        circlePosts.deleteById(post.getId());
        assertEquals(404, assertThrows(BusinessException.class,
                () -> reportService.createReport(circleRequest(), reporter.getId())).getCode());
        assertEquals(0, reportService.getMyReports(1, 10, reporter.getId()).getTotal());
    }

    @Test
    void rejectKeepsTheDynamicIntactAndCanBeSubmittedAgain() {
        CirclePost post = circle(0);
        Long id = reportService.createReport(circleRequest(), reporter.getId());
        setUpAdminContext();
        reportService.handleReport(id, decision(1), admin.getId());
        assertNotNull(circlePosts.selectById(post.getId()));
        SecurityContextHolder.clearContext();
        assertNotEquals(id, reportService.createReport(circleRequest(), reporter.getId()));
    }

    @Test
    void onlyTheActingAdminCanResolveAReport() {
        CirclePost post = circle(0);
        Long id = reportService.createReport(circleRequest(), reporter.getId());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserContext(reporter.getId(), "user"), null, Collections.emptyList()));
        assertEquals(403, assertThrows(BusinessException.class,
                () -> reportService.handleReport(id, decision(2), reporter.getId())).getCode());
        setUpAdminContext();
        assertEquals(403, assertThrows(BusinessException.class,
                () -> reportService.handleReport(id, decision(2), reporter.getId())).getCode());
        assertNotNull(circlePosts.selectById(post.getId()));
        assertEquals(0, blogReportMapper.selectById(id).getStatus());
    }

    @Test
    void staleDynamicCanOnlyBeDismissed() {
        CirclePost post = circle(0);
        Long id = reportService.createReport(circleRequest(), reporter.getId());
        circlePosts.deleteById(post.getId());
        setUpAdminContext();
        assertEquals(404, assertThrows(BusinessException.class,
                () -> reportService.handleReport(id, decision(2), admin.getId())).getCode());
        assertEquals(0, blogReportMapper.selectById(id).getStatus());
        reportService.handleReport(id, decision(1), admin.getId());
        assertEquals(1, blogReportMapper.selectById(id).getStatus());
        assertNotNull(blogPostMapper.selectById(testPost.getId()));
    }

    @Test
    void verifyingAnArticleCannotDeleteTheDynamic() {
        CirclePost dynamic = circle(0);
        Long id = reportService.createReport(createReportRequest("post", testPost.getId(), "违规"), reporter.getId());
        setUpAdminContext();
        reportService.handleReport(id, decision(2), admin.getId());
        assertNotNull(circlePosts.selectById(dynamic.getId()));
        assertNull(blogPostMapper.selectById(testPost.getId()));
    }

    @Test
    void accountReportsCannotBypassAdminAccountProtection() {
        Long id = reportService.createReport(createReportRequest("user", admin.getId(), "违规"), reporter.getId());
        setUpAdminContext();
        assertThrows(BusinessException.class, () -> reportService.handleReport(id, decision(2), admin.getId()));
        assertEquals(1, sysUserMapper.selectById(admin.getId()).getStatus());
        assertEquals(0, blogReportMapper.selectById(id).getStatus());
    }
}
