package com.example.edu_project.controller;

import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.entity.BlogPost;
import com.example.edu_project.entity.CirclePost;
import com.example.edu_project.entity.SysUser;
import com.example.edu_project.mapper.BlogPostMapper;
import com.example.edu_project.mapper.CirclePostMapper;
import com.example.edu_project.mapper.SysUserMapper;
import com.example.edu_project.service.circle.CircleBookmarkService;
import com.example.edu_project.service.circle.CircleService;
import com.example.edu_project.service.social.BlogCollectService;
import com.example.edu_project.service.social.FollowService;
import com.example.edu_project.service.social.NotificationService;
import com.example.edu_project.utils.JwtUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"campus.api-prefix=/api", "rate-limit.circle-general=200"})
@AutoConfigureMockMvc(printOnlyOnFailure = false, print = org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint.NONE)
@Transactional
class CircleBookmarkTest {
    private static final String ROUTE = "/api/circle/bookmarks";
    @Autowired MockMvc mvc;
    @Autowired JwtUtils sessions;
    @Autowired SysUserMapper users;
    @Autowired CircleService circle;
    @Autowired CircleBookmarkService bookmarks;
    @Autowired CirclePostMapper posts;
    @Autowired FollowService follows;
    @Autowired NotificationService notifications;
    @Autowired BlogCollectService articleCollections;
    @Autowired BlogPostMapper articles;
    private SysUser author;
    private SysUser reader;

    private SysUser member(String name) {
        SysUser user = new SysUser();
        user.setUsername(name);
        user.setNickname(name);
        user.setPassword("fixture");
        user.setStatus(1);
        user.setRole("user");
        users.insert(user);
        return user;
    }

    @BeforeEach
    void setUp() {
        author = member("bookmarkAuthor");
        reader = member("bookmarkReader");
    }

    private Long publish(String text, int visibility) {
        return circle.createPost(text, null, null, null, null, author.getId(), visibility, 1, 1, null);
    }

    @Test
    void apiRequiresASessionAndBoundsTheBatch() throws Exception {
        mvc.perform(get(ROUTE)).andExpect(status().isUnauthorized());
        mvc.perform(get(ROUTE + "/status").param("postIds", "1")).andExpect(status().isUnauthorized());
        mvc.perform(put(ROUTE + "/1")).andExpect(status().isUnauthorized());
        mvc.perform(delete(ROUTE + "/1")).andExpect(status().isUnauthorized());

        String auth = "Bearer " + sessions.openSession(reader).getToken();
        for (String ids : List.of("", "0", "1,-2", "1,,3", "1,".repeat(100) + "1")) {
            mvc.perform(get(ROUTE + "/status").header("Authorization", auth).param("postIds", ids))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get(ROUTE).header("Authorization", auth).param("pageSize", "101"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(ROUTE + "/" + publish("个人动态", 2)).header("Authorization", auth))
                .andExpect(status().isNotFound());
    }

    @Test
    void apiUsesTheSessionOwnerAndPreservesOrderOnRetries() throws Exception {
        String auth = "Bearer " + sessions.openSession(reader).getToken();
        String other = "Bearer " + sessions.openSession(author).getToken();
        Long first = publish("图书馆", 0);
        Long second = publish("读书会", 0);
        for (Long id : List.of(first, second, first)) {
            mvc.perform(put(ROUTE + "/" + id).header("Authorization", auth))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(true));
        }
        mvc.perform(get(ROUTE).header("Authorization", auth).param("pageSize", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.pages").value(2))
                .andExpect(jsonPath("$.data.current").value(1))
                .andExpect(jsonPath("$.data.records[0].id").value(second))
                .andExpect(jsonPath("$.data.records[0].userId").value(author.getId()));
        mvc.perform(get(ROUTE).header("Authorization", other).param("userId", reader.getId().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(delete(ROUTE + "/" + second).header("Authorization", other))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(false));
        mvc.perform(get(ROUTE + "/status").header("Authorization", auth)
                        .param("postIds", first + "," + second + "," + first))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0]").value(first)).andExpect(jsonPath("$.data[1]").value(second));
        for (int i = 0; i < 2; i++) {
            mvc.perform(delete(ROUTE + "/" + first).header("Authorization", auth))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(false));
        }
        assertEquals(List.of(second), bookmarks.status(reader.getId(), List.of(first, second)));
        assertEquals(0, notifications.getNotificationList(1, 10, author.getId()).getTotal());
        assertEquals(0L, posts.selectById(second).getViewCount());
        assertEquals(0, posts.selectById(second).getLikeCount());
    }

    @Test
    void scopeIsAppliedBeforePaginationAndRecheckedAfterUnfollow() {
        Long owner = reader.getId();
        Long first = publish("公共活动", 0);
        Long restricted = publish("仅关注者", 1);
        bookmarks.save(owner, first);
        follows.follow(author.getId(), owner);
        bookmarks.save(owner, restricted);
        assertEquals(2, bookmarks.page(owner, 1, 1).getTotal());
        follows.unfollow(author.getId(), owner);
        var page = bookmarks.page(owner, 1, 1);
        assertEquals(1, page.getTotal());
        assertEquals(first, page.getRecords().getFirst().getId());
        assertEquals(List.of(first), bookmarks.status(owner, List.of(first, restricted)));
        assertThrows(BusinessException.class, () -> bookmarks.save(owner, restricted));
        bookmarks.remove(owner, restricted);
        follows.follow(author.getId(), owner);
        assertEquals(1, bookmarks.page(owner, 1, 10).getTotal());
    }

    @Test
    void deletedHiddenOrPrivatePostsDoNotAppearInListsOrStatuses() {
        Long owner = reader.getId();
        Long deleted = publish("已取消", 0);
        Long hidden = publish("已下架", 0);
        Long personal = publish("仅自己可见", 0);
        List<Long> ids = List.of(deleted, hidden, personal);
        ids.forEach(id -> bookmarks.save(owner, id));
        circle.deletePost(deleted, author.getId());
        CirclePost update = new CirclePost();
        update.setId(hidden);
        update.setStatus(0);
        posts.updateById(update);
        circle.updatePost(personal, null, null, null, null, null, 2, null, null, author.getId());
        assertTrue(bookmarks.status(owner, ids).isEmpty());
        assertEquals(0, bookmarks.page(owner, 1, 10).getTotal());
        for (Long id : ids) {
            assertThrows(BusinessException.class, () -> bookmarks.save(owner, id));
            bookmarks.remove(owner, id);
        }
    }

    @Test
    void articleCollectionsRemainIndependent() {
        BlogPost article = new BlogPost();
        article.setUserId(author.getId());
        article.setTitle("读书笔记");
        article.setContent("读书笔记正文");
        article.setStatus(1);
        articles.insert(article);
        Long owner = reader.getId();
        articleCollections.toggleCollect(article.getId(), owner);
        Long id = publish("学习小组", 0);
        assertEquals(0, bookmarks.page(owner, 1, 10).getTotal());
        bookmarks.save(owner, id);
        bookmarks.remove(owner, id);
        assertEquals(article.getId(), articleCollections.getMyCollections(owner, 1, 10)
                .getRecords().getFirst().getPostId());
    }
}
