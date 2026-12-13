package com.example.edu_project.service.impl;

import com.example.edu_project.common.exception.BusinessException;
import com.example.edu_project.dto.post.*;
import com.example.edu_project.service.content.TrendingService;
import com.example.edu_project.service.post.BlogPostService;
import com.example.edu_project.mapper.BlogPostTagMapper;
import com.example.edu_project.vo.content.HotContentVO;
import com.example.edu_project.vo.post.PostListResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class PostLifecycleIntegrationTest {
    @Autowired JdbcTemplate db;
    @Autowired BlogPostService posts;
    @Autowired BlogPostTagMapper memberships;
    @Autowired TrendingService trends;
    @Autowired MockMvc web;

    private PostCreateRequest post(String title) {
        PostCreateRequest value = new PostCreateRequest();
        value.setTitle(title);
        value.setContent("campus notes");
        return value;
    }

    private LocalDate today() {
        return LocalDate.now(ZoneId.of("Asia/Shanghai"));
    }

    @Test
    void filtersAndStablePagingAreSharedAcrossRealHttpEndpoints() throws Exception {
        var first = post("校园 100%");
        first.setTagNames(List.of("paper", "paper"));
        long a = posts.createPost(first, 707L);
        long b = posts.createPost(post("校园 1000"), 708L);
        long tag = posts.getPostDetail(a).getTags().getFirst().getId();
        web.perform(get("/post/list").param("userId", "707")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].id").value(a));
        web.perform(get("/post/list").param("userId", "708")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].id").value(b));
        web.perform(get("/post/list").param("tagId", Long.toString(tag)))
                .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.records[0].id").value(a));
        web.perform(get("/post/search/advanced").param("keyword", "100%"))
                .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.records[0].id").value(a));
        PostQueryRequest query = new PostQueryRequest();
        query.setSort("hot");
        query.setPageSize(1);
        assertThat(posts.getPostList(query).getRecords()).extracting(PostListResponse::getId).containsExactly(b);
        query.setPageNum(2);
        assertThat(posts.getPostList(query).getRecords()).extracting(PostListResponse::getId).containsExactly(a);
        assertThat(posts.getMyPosts(707L, 2, 1).getTotal()).isEqualTo(1);
    }

    @Test
    void editClearsNullableFieldsAndCanReattachPreviousTags() {
        db.update("INSERT INTO blog_topic(id,name,status) VALUES(47701,'Campus diary',1)");
        var article = post("Revisions");
        article.setSummary("summary");
        article.setCoverImage("/uploads/a.png");
        article.setTopicIds(List.of(47701L, 47701L));
        article.setTagNames(List.of("grammar"));
        long id = posts.createPost(article, 707L);
        article.setId(id);
        PostAdvancedSearchRequest q = new PostAdvancedSearchRequest();
        q.setTopicId(47701L);
        assertThat(posts.advancedSearch(q).getRecords()).extracting(PostListResponse::getTopicName)
                .containsExactly("Campus diary");
        assertThat(assertThrows(BusinessException.class, () -> posts.updatePost(article, 708L)).getCode()).isEqualTo(403);
        db.update("UPDATE blog_post SET view_count=877 WHERE id=?", id);
        article.setTopicIds(List.of());
        article.setSummary(null);
        article.setCoverImage(null);
        article.setTagNames(null);
        posts.updatePost(article, 707L);
        assertThat(posts.advancedSearch(q).getTotal()).isZero();
        assertThat(db.queryForObject("SELECT post_count FROM blog_topic WHERE id=47701", Integer.class)).isZero();
        article.setTagNames(List.of("grammar"));
        posts.updatePost(article, 707L);
        posts.updatePost(article, 707L);
        var read = posts.getPostDetail(id);
        assertThat(read.getViewCount()).isEqualTo(877);
        assertThat(read.getTags()).hasSize(1);
        assertThat(read.getCoverImage()).isNull();
        assertThat(read.getSummary()).isNull();
        assertThat(read.getTopicId()).isNull();
        posts.adminDeletePost(id, 709L);
        assertThat(posts.getPostList(new PostQueryRequest()).getRecords()).isEmpty();
        assertThat(trends.getHotTags().getRecords()).isEmpty();
    }

    @Test
    void draftSaveReplacesSnapshotAndNeverTransfersOwnership() {
        var draft = new SaveDraftRequest();
        draft.setTagNames(List.of("reading"));
        draft.setTitle("one");
        draft.setTopicId(478L);
        draft.setSummary("first");
        draft.setPostId(posts.createPost(post("published"), 707L));
        assertThat(assertThrows(BusinessException.class, () -> posts.saveDraft(708L, draft)).getCode()).isEqualTo(403);
        long id = posts.saveDraft(707L, draft);
        assertThat(posts.saveDraft(707L, draft)).isEqualTo(id);
        draft.setDraftId(id);
        draft.setPostId(null);
        draft.setSummary(null);
        draft.setTopicId(null);
        draft.setTagNames(List.of());
        assertThat(assertThrows(BusinessException.class, () -> posts.saveDraft(708L, draft)).getCode()).isEqualTo(403);
        posts.saveDraft(707L, draft);
        var read = posts.getLatestDraft(707L);
        assertThat(read.getDraftId()).isEqualTo(id);
        assertThat(read.getTagIds()).isNullOrEmpty();
        assertThat(read.getSummary()).isNull();
        assertThat(read.getPostId()).isNull();
        assertThat(read.getTopicId()).isNull();
    }

    @Test
    void trendsOnlyCountVisibleItemsAndPaginateBeyondFirstHundred() throws Exception {
        long id = posts.createPost(post("live"), 707L);
        long hidden = posts.createPost(post("hidden"), 707L);
        db.update("INSERT INTO blog_trending(post_id, score, date) VALUES(?,?,?)", id, 7, today().minusDays(6).toString());
        db.update("INSERT INTO blog_trending(post_id, score, date) VALUES(?,?,?)", hidden, 9000, today().toString());
        db.update("UPDATE blog_post SET status=2 WHERE id=?", hidden);
        for (int i = 0; i < 105; i++) {
            db.update("INSERT INTO blog_circle_post(user_id,content,visibility,like_count,view_count,create_time) VALUES(?,?,?,?,?,?)",
                    707L, "note " + i, i == 104 ? 2 : 0, 0, i == 103 ? 1500 : 0, today() + " 00:10:00");
        }
        assertThat(trends.getHotPosts(1, 10).getTotal()).isEqualTo(1);
        assertThat(trends.getHotPosts(2, 1).getTotal()).isEqualTo(1);
        var front = trends.getHotContent(1, 2);
        assertThat(front.getTotal()).isEqualTo(105);
        assertThat(front.getRecords()).extracting(HotContentVO::getType).containsExactly(1, 0);
        assertThat(front.getRecords().getFirst().getContent()).isEqualTo("note 103");
        web.perform(get("/trending/content").param("pageNum","11").param("pageSize","10"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(105))
                .andExpect(jsonPath("$.data.records.length()").value(5));
    }

    @Test
    void dailyRefreshIsBatchedAndKeepsOneSnapshotPerArticleDay() {
        for (int i = 0; i < 151; i++) {
            db.update("INSERT INTO blog_post (user_id,title,content,view_count) VALUES (?,?,?,?)", 707L, "entry " + i,"paper",i);
        }
        trends.scheduledUpdateAllTrending();
        long id = trends.getHotPosts(1,1).getRecords().getFirst().getId();
        long row = db.queryForObject("SELECT id FROM blog_trending WHERE post_id=?",Long.class,id);
        db.update("UPDATE blog_post SET like_count=4 WHERE id=?",id);
        trends.updatePostTrending(id);
        assertThat(trends.getHotPosts(1,1).getRecords().getFirst().getScore()).isEqualTo(170);
        assertThat(db.queryForObject("SELECT id FROM blog_trending WHERE post_id=?",Long.class,id)).isEqualTo(row);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM blog_trending",Integer.class)).isEqualTo(151);
    }

    @Test
    void viewsAreDeduplicatedAndTagCountsExcludeHiddenPosts() {
        var article = post("campus updates");
        article.setTagNames(List.of("reading club"));
        long id = posts.createPost(article, 707L);
        long tag = posts.getPostDetail(id).getTags().getFirst().getId();
        posts.incrementViewCount(id, "reader-a");
        posts.incrementViewCount(id, "reader-a");
        posts.incrementViewCount(id, "reader-b");
        assertThat(memberships.countPublishedPosts(List.of(tag))).containsExactly(new BlogPostTagMapper.TagCount(tag, 1L));
        db.update("UPDATE blog_post SET status=2 WHERE id=?", id);
        posts.incrementViewCount(id, "reader-c");
        assertThat(memberships.countPublishedPosts(List.of(tag))).isEmpty();
        assertThat(db.queryForObject("SELECT view_count FROM blog_post WHERE id=?", Long.class, id)).isEqualTo(2);
    }

    @Test
    void tagRankUsesAllPublishedPostsNotTheNewestHundredTagIds() {
        var article = post("Campus");
        article.setTagNames(List.of("old favourite"));
        posts.createPost(article, 707L);
        for (int i = 0; i < 102; i++) db.update("INSERT INTO blog_tag(name) VALUES(?)", "unused" + i);
        assertThat(trends.getHotTags().getRecords().getFirst().getName()).isEqualTo("old favourite");
    }
}
