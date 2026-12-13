package com.example.edu_project.service.impl;

import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.dto.social.CommentCreateRequest;
import com.example.edu_project.entity.BlogPost;
import com.example.edu_project.entity.CirclePost;
import com.example.edu_project.event.CommentCreatedEvent;
import com.example.edu_project.event.CollectCreatedEvent;
import com.example.edu_project.event.LikeCreatedEvent;
import com.example.edu_project.mapper.BlogPostMapper;
import com.example.edu_project.entity.SysUser;
import com.example.edu_project.mapper.CirclePostMapper;
import com.example.edu_project.mapper.SysUserMapper;
import com.example.edu_project.service.circle.CircleService;
import com.example.edu_project.service.content.TopicService;
import com.example.edu_project.service.social.BlogCollectService;
import com.example.edu_project.service.social.BlogCommentService;
import com.example.edu_project.service.social.BlogLikeService;
import com.example.edu_project.service.social.FollowService;
import com.example.edu_project.service.social.MessageService;
import com.example.edu_project.service.social.NotificationService;
import com.example.edu_project.vo.social.ConversationVO;
import com.example.edu_project.vo.social.MessageVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@RecordApplicationEvents
class SocialLifecycleTest {
    @Autowired ApplicationEvents events;
    @Autowired BlogPostMapper articles;
    @Autowired BlogLikeService likes;
    @Autowired BlogCollectService collections;
    @Autowired BlogCommentService comments;
    @Autowired SysUserMapper users;
    @Autowired CirclePostMapper posts;
    @Autowired CircleService circle;
    @Autowired TopicService topics;
    @Autowired FollowService follows;
    @Autowired MessageService messages;
    @Autowired NotificationService notices;
    @Autowired JdbcTemplate jdbc;
    private Long author;
    private Long reader;

    private Long member(String name) {
        SysUser user = new SysUser();
        user.setUsername(name);
        user.setNickname(name);
        user.setPassword("fixture");
        user.setStatus(1);
        user.setRole("user");
        user.setFollowingCount(0);
        user.setFollowerCount(0);
        users.insert(user);
        return user.getId();
    }

    @BeforeEach
    void setUp() {
        author = member("campusWriter");
        reader = member("campusReader");
    }

    private Long post(int visibility) {
        return circle.createPost("校友活动", null, null, null, null, author, visibility, 1, 1, null);
    }

    @Test
    void followsAreIdempotentAndFilterBeforePagination() {
        Long disabled = member("campusOld");
        follows.follow(author, reader);
        follows.follow(author, disabled);
        jdbc.update("UPDATE sys_user SET status = 0 WHERE id = ?", disabled);
        assertEquals("already_following", follows.follow(author, reader).getAction());
        var first = follows.getFollowers(author, 1, 1);
        assertEquals(1, first.getTotal());
        assertEquals(reader, first.getRecords().getFirst().getId());
        assertEquals(1, follows.getFollowers(author, 2, 1).getTotal());
        follows.unfollow(author, reader);
        assertFalse(follows.isFollowing(author, reader));
        assertEquals("not_following", follows.unfollow(author, reader).getAction());
        assertEquals(1, follows.follow(author, reader).getFollowingCount());
        assertTrue(follows.isFollowing(author, reader));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM blog_follow WHERE follower_id=? AND following_id=?",
                Integer.class, reader, author));
    }

    @Test
    void visibilityFollowsTheActiveRelationshipAcrossAllReadPaths() {
        Long id = post(1);
        post(2);
        assertTrue(circle.getUserPosts(author, 1, 20, reader).getRecords().isEmpty());
        assertTrue(circle.getFollowingFeed(1, 20, reader).isEmpty());
        follows.follow(author, reader);
        assertEquals(1, circle.getUserPosts(author, 1, 20, reader).getTotal());
        assertEquals(id, circle.getFollowingFeed(1, 20, reader).getFirst().getId());
        assertEquals(id, circle.searchPosts("校友活动", 1, 20, reader).getFirst().getId());
        assertEquals(id, circle.getPostDetail(id, reader).getId());
        follows.unfollow(author, reader);
        assertEquals(0, circle.getUserPosts(author, 1, 20, reader).getTotal());
        assertThrows(BusinessException.class, () -> circle.createComment(id, "已报名", null, null, reader));
    }

    @Test
    void restoredLikesAndDeletedCommentTreesKeepCorrectCounters() {
        Long id = post(0);
        assertEquals(1, circle.toggleLike(id, reader).getLikeCount());
        assertEquals(0, circle.toggleLike(id, reader).getLikeCount());
        assertEquals(1, circle.toggleLike(id, reader).getLikeCount());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM blog_circle_like WHERE post_id=?",
                Integer.class, id));
        Long root = circle.createComment(id, "参与", null, null, reader);
        Long reply = circle.createComment(id, "欢迎", root, reader, author);
        circle.createComment(id, "收到", reply, author, reader);
        Long other = circle.createComment(id, "另一条", null, null, author);
        circle.deleteComment(root, reader);
        assertEquals(1, posts.selectById(id).getCommentCount());
        assertEquals(other, circle.getComments(id, reader).getFirst().getId());
    }

    @Test
    void repostNoLongerExpandsHiddenSourcesAndDeletionClearsLink() {
        Long source = post(0);
        Long shared = circle.createPost("转发", null, null, null, source, reader, 0, 1, 1, null);
        assertTrue(circle.checkRepostStatus(source, reader));
        assertEquals(author, circle.getPostDetail(shared, reader).getRepostPost().getUserId());
        jdbc.update("UPDATE blog_circle_post SET status=0 WHERE id=?", source);
        var visible = circle.getPostDetail(shared, reader);
        assertNull(visible.getRepostPost());
        assertTrue(visible.getOriginalPostHidden());
        circle.deletePost(shared, reader);
        assertFalse(circle.checkRepostStatus(source, reader));
        assertEquals(0, posts.selectById(source).getRepostCount());
        assertThrows(BusinessException.class, () -> circle.getPostDetail(source, author));
    }

    @Test
    void topicAndMediaEditsClearFieldsWithoutResettingInteractions() {
        Long topic = topics.getOrCreateTopic("实习交流");
        Long id = circle.createPost("站内 #实习交流", List.of("/uploads/a.jpg"), null, null, null, author,
                0, 1, 1, List.of(topic, topic));
        assertEquals(1, topics.getById(topic).getPostCount());
        assertEquals(List.of(topic), posts.selectById(id).getTopicIds());
        assertEquals(id, circle.getPostsByTopic(topic, 1, 20, reader).getFirst().getId());
        circle.toggleLike(id, reader);
        circle.updatePost(id, "修改后", List.of(), null, null, List.of(), null, null, null, author);
        CirclePost after = posts.selectById(id);
        assertEquals(1, after.getLikeCount());
        assertEquals(1, after.getContentType());
        assertEquals(List.of(), after.getTopicIds());
        assertTrue(circle.getPostDetail(id, reader).getImages().isEmpty());
        assertEquals(0, topics.getById(topic).getPostCount());
    }

    @Test
    void conversationCountsIncludeOldAndBusyThreadsAndIgnoreRemovedMessages() {
        Long peer = member("campusPeer");
        jdbc.update("INSERT INTO blog_message(sender_id, receiver_id, content, create_time) VALUES(?,?,?,?)",
                peer, reader, "上学期", "2023-01-01 10:00:00");
        jdbc.batchUpdate("INSERT INTO blog_message(sender_id, receiver_id, content, create_time) VALUES(?,?,?,?)",
                IntStream.range(0, 1002).mapToObj(i -> new Object[]{author, reader, "消息" + i,
                        "2025-01-01 10:00:00"}).toList());
        List<ConversationVO> conversations = messages.getConversations(reader);
        assertEquals(2, conversations.size());
        assertEquals("消息1001", conversations.getFirst().getLastMessage());
        assertEquals(1002, conversations.getFirst().getMessageCount());
        assertEquals(1002, conversations.getFirst().getUnreadCount());
        assertEquals(peer, conversations.getLast().getConversationId());
        var latest = messages.getConversationMessages(reader, author, 1, 2).getRecords();
        assertEquals(List.of("消息1000", "消息1001"), latest.stream().map(MessageVO::getContent).toList());
        messages.deleteMessage(latest.getLast().getId(), reader);
        assertEquals("消息1000", messages.getConversations(reader).getFirst().getLastMessage());
        messages.markConversationAsRead(reader, author);
        assertEquals(1L, messages.getUnreadCount(reader));
        assertEquals(0, messages.getConversations(reader).getFirst().getUnreadCount());
    }

    @Test
    void messageNotificationAndBadgeStayInSyncAfterReadAndDelete() {
        assertEquals(0, notices.getNotificationList(1, 10, reader).getTotal());
        MessageVO sent = messages.sendMessage(author, reader, "报名通知");
        assertEquals(1L, notices.getUnreadCount(reader));
        var notice = notices.getNotificationList(1, 10, reader).getRecords().getFirst();
        assertEquals("MESSAGE", notice.getType());
        assertEquals(sent.getId(), notice.getTargetId());
        notices.markAllAsRead(reader);
        assertEquals(1, notices.getNotificationList(1, 10, reader).getRecords().getFirst().getIsRead());
        notices.deleteNotification(notice.getId(), reader);
        assertEquals(0, notices.getNotificationList(1, 10, reader).getTotal());
    }

    private Long article() {
        BlogPost article = new BlogPost();
        article.setUserId(author);
        article.setTitle("选课指南");
        article.setContent("课程目录");
        article.setStatus(1);
        articles.insert(article);
        return article.getId();
    }

    private Long comment(Long postId, Long parent, Long userId) {
        CommentCreateRequest request = new CommentCreateRequest();
        request.setPostId(postId);
        request.setParentId(parent);
        request.setContent("图书馆");
        return comments.createComment(request, userId);
    }

    @Test
    void articleRepliesStayTogetherAndNotifyTheImmediateParent() {
        Long id = article();
        Long first = comment(id, null, reader);
        Long second = comment(id, null, author);
        Long reply = comment(id, first, author);
        Long nested = comment(id, reply, reader);

        var page = comments.getCommentsByPostId(id, 2, 1);
        assertEquals(2, page.getTotal());
        var thread = page.getRecords().getFirst();
        assertEquals(first, thread.getId());
        assertEquals(nested, thread.getReplies().getFirst().getReplies().getFirst().getId());
        assertEquals(List.of(author, author, reader, author), events.stream(CommentCreatedEvent.class)
                .map(CommentCreatedEvent::getRecipientUserId).toList());
        comments.deleteComment(first, reader);
        assertEquals(1, articles.selectById(id).getCommentCount());
        assertEquals(second, comments.getCommentsByPostId(id, 1, 1).getRecords().getFirst().getId());
    }

    @Test
    void articleReactionsGiveLiveTotalsAndExcludeUnpublishedArticles() {
        Long id = article();
        assertEquals(0, likes.checkLikeStatus(id, author).getLikeCount());
        assertEquals(1, likes.toggleLike(id, reader).getLikeCount());
        assertEquals(1, likes.checkLikeStatus(id, author).getLikeCount());
        assertEquals(1, collections.toggleCollect(id, reader).getCollectCount());
        assertEquals(0, collections.toggleCollect(id, reader).getCollectCount());
        assertEquals(1, collections.toggleCollect(id, reader).getCollectCount());
        assertEquals(1, events.stream(LikeCreatedEvent.class).count());
        assertEquals(2, events.stream(CollectCreatedEvent.class).count());
        assertEquals(1, collections.getMyCollections(reader, 2, 1).getTotal());
        BlogPost unpublished = new BlogPost();
        unpublished.setId(id);
        unpublished.setStatus(0);
        articles.updateById(unpublished);
        assertEquals(0, likes.getMyLikes(reader, 1, 1).getTotal());
        assertEquals(0, collections.getMyCollections(reader, 1, 1).getTotal());
        assertThrows(BusinessException.class, () -> likes.toggleLike(id, reader));
    }

    @Test
    void circleRepliesNotifyTheSelectedParticipantOfThisThread() {
        Long id = post(0);
        Long root = circle.createComment(id, "有人一起参加吗", null, null, reader);
        circle.createComment(id, "我也去", root, null, author);
        var notification = notices.getNotificationList(1, 10, reader).getRecords().getFirst();
        assertEquals("REPLY", notification.getType());
        assertEquals("CIRCLE_POST", notification.getTargetType());
        assertEquals(id, notification.getTargetId());
        circle.createComment(id, "图书馆碰头", root, author, reader);
        assertEquals("REPLY", notices.getNotificationList(1, 10, author).getRecords().getFirst().getType());
        Long unrelated = member("campusOther");
        assertThrows(BusinessException.class, () -> circle.createComment(id, "见面", root, unrelated, reader));
    }
}
