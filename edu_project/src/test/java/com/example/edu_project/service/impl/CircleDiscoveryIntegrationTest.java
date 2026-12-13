package com.example.edu_project.service.impl;

import com.example.edu_project.dto.circle.CircleFeedQuery;
import com.example.edu_project.mapper.BlogFollowMapper;
import com.example.edu_project.service.circle.CircleService;
import com.example.edu_project.service.content.TopicService;
import com.example.edu_project.utils.UserContext;
import com.example.edu_project.vo.circle.CirclePostVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class CircleDiscoveryIntegrationTest {
    private static final String FEED = "/circle/feed/recommend";
    private static final long AUTHOR = 8121L;
    private static final long FOLLOWER = 8122L;
    private static final long TOPIC = 307L;
    private static final long OTHER = 1307L;

    @Autowired JdbcTemplate db;
    @Autowired CircleService circles;
    @Autowired BlogFollowMapper follows;
    @Autowired TopicService topics;
    @Autowired MockMvc web;

    @BeforeEach
    void setUp() {
        db.update("INSERT INTO blog_topic(id,name,status,trending_score) VALUES(?,?,1,0)", TOPIC, "自习搭子");
        db.update("INSERT INTO blog_topic(id,name,status,trending_score) VALUES(?,?,1,999)", OTHER, "校园跑");
    }

    private long post(String text, int visibility, Long... ids) {
        return circles.createPost(text, null, null, null, null, AUTHOR, visibility, 1, 1, List.of(ids));
    }

    @Test
    void filterCombinesNumericTopicAndLiteralKeywordBeforePaging() throws Exception {
        long hit = post("期末 100%_! 冲刺", 0, OTHER, TOPIC);
        post("期末 1000a! 冲刺", 0, TOPIC);
        post("期末 100%_! 冲刺", 0, OTHER);
        post("期末 100%_! 冲刺", 2, TOPIC);
        web.perform(get(FEED).param("topicId", "307").param("keyword", " 100%_! ").param("pageSize", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].id").value(hit))
                .andExpect(jsonPath("$.data[0].topicNames[1]").value("自习搭子"));
        web.perform(get("/topic/307/posts"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(2));
        web.perform(get(FEED).param("topicId", "307").param("keyword", "100%_!").param("pageNum", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void ranksAllVisibleRowsBeforeLimitWithPinnedAndStableTieBreakers() throws Exception {
        long pinned = post("置顶", 0, TOPIC);
        long views = post("浏览", 0, TOPIC);
        long likes = post("赞", 0, TOPIC);
        long latest = post("最新", 0, TOPIC);
        long hidden = post("隐藏", 0, TOPIC);
        db.update("UPDATE blog_circle_post SET create_time='2026-01-01 00:00:00' WHERE user_id=?", AUTHOR);
        db.update("UPDATE blog_circle_post SET is_top=1 WHERE id=?", pinned);
        db.update("UPDATE blog_circle_post SET status=0,is_top=1,view_count=9000 WHERE id=?", hidden);
        db.update("UPDATE blog_circle_post SET view_count=23 WHERE id=?", views);
        db.update("UPDATE blog_circle_post SET like_count=1,comment_count=1,repost_count=1 WHERE id=?", likes);
        web.perform(get(FEED).param("topicId","307"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[1].id").value(latest));
        web.perform(get(FEED).param("topicId","307").param("sort","hot").param("pageSize","2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].id").value(pinned))
                .andExpect(jsonPath("$.data[1].id").value(likes));
        web.perform(get(FEED).param("topicId","307").param("sort","hot").param("pageSize","2").param("pageNum","2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].id").value(views))
                .andExpect(jsonPath("$.data[1].id").value(latest));
    }

    @Test
    void topicDiscoveryCountsExactlyTheReadersVisiblePosts() throws Exception {
        long pub = post("公开", 0, TOPIC);
        long restricted = post("关注者", 1, TOPIC);
        long mine = post("仅自己", 2, TOPIC);
        long deleted = post("已删除", 0, TOPIC);
        db.update("UPDATE blog_circle_post SET is_deleted=1 WHERE id=?", deleted);
        post("其他话题仅自己", 2, OTHER);
        db.update("INSERT INTO blog_follow(follower_id,following_id) VALUES(?,?)", FOLLOWER, AUTHOR);
        web.perform(get("/topic/hot").param("limit","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].id").value(TOPIC))
                .andExpect(jsonPath("$.data[0].postCount").value(1))
                .andExpect(jsonPath("$.data[0].trendingScore").value(1));
        web.perform(get("/topic/list").param("pageSize","1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.records[0].postCount").value(1))
                .andExpect(jsonPath("$.data.total").value(2));
        web.perform(get("/topic/search").param("keyword","自习"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].postCount").value(1));
        var filter = new CircleFeedQuery(1, 20, TOPIC, null, "hot");
        assertThat(circles.getRecommendFeed(filter, null)).extracting(CirclePostVO::getId).containsExactly(pub);
        assertThat(circles.getRecommendFeed(filter, AUTHOR)).extracting(CirclePostVO::getId)
                .containsExactlyInAnyOrder(pub, restricted, mine);
        assertThat(circles.getRecommendFeed(filter, FOLLOWER)).extracting(CirclePostVO::getId)
                .containsExactlyInAnyOrder(pub, restricted);
        var oldContext = SecurityContextHolder.getContext();
        try {
            var viewer = SecurityContextHolder.createEmptyContext();
            viewer.setAuthentication(new UsernamePasswordAuthenticationToken(new UserContext(FOLLOWER, "user"), null, List.of()));
            SecurityContextHolder.setContext(viewer);
            assertThat(topics.getTopicById(TOPIC).getPostCount()).isEqualTo(2);
            follows.logicalDeleteById(follows.selectRawByFollowerAndFollowing(FOLLOWER, AUTHOR).getId());
            assertThat(topics.getTopicById(TOPIC).getPostCount()).isEqualTo(1);
        } finally {
            SecurityContextHolder.setContext(oldContext);
        }
    }

    @Test
    void invalidFiltersDoNotFallBackToAnUnfilteredFeed() throws Exception {
        post("公开", 0, TOPIC);
        db.update("UPDATE blog_topic SET status=0 WHERE id=?", TOPIC);
        web.perform(get(FEED).param("topicId","307")).andExpect(status().isNotFound());
        web.perform(get(FEED).param("topicId","0")).andExpect(status().isBadRequest());
        web.perform(get(FEED).param("sort","popular")).andExpect(status().isBadRequest());
        web.perform(get(FEED).param("pageSize","101")).andExpect(status().isBadRequest());
    }
}
