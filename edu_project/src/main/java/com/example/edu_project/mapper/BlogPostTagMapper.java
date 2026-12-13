package com.example.edu_project.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.edu_project.entity.BlogPostTag;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Delete;

import java.util.List;

/**
 * 帖子-标签关联 Mapper 接口
 */
@Mapper
public interface BlogPostTagMapper extends BaseMapper<BlogPostTag> {

    record TagCount(Long tagId, Long total) {}

    @Select("""
            <script>
            SELECT pt.tag_id, COUNT(*) AS total FROM blog_post_tag pt
            JOIN blog_post p ON p.id = pt.post_id AND p.is_deleted = 0 AND p.status = 1
            WHERE pt.is_deleted = 0 AND pt.tag_id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            GROUP BY pt.tag_id
            </script>
            """)
    List<TagCount> countPublishedPosts(@Param("ids") List<Long> ids);

    record TagRow(Long postId, Long tagId, String name) {}

    @Select("""
            <script>
            SELECT pt.post_id, pt.tag_id, t.name FROM blog_post_tag pt
            JOIN blog_tag t ON t.id = pt.tag_id AND t.is_deleted = 0
            WHERE pt.is_deleted = 0 AND pt.post_id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY pt.post_id, pt.id
            </script>
            """)
    List<TagRow> selectActiveTags(@Param("ids") List<Long> ids);

    // Pure membership rows have no independent history. Soft deletion would retain
    // the unique (post_id, tag_id) key and prevent re-adding a previous tag.
    @Delete("DELETE FROM blog_post_tag WHERE post_id = #{postId}")
    void clearMemberships(@Param("postId") Long postId);

    /**
     * 批量插入文章标签关联
     */
    void batchInsertPostTags(@Param("postId") Long postId, @Param("tagIds") List<Long> tagIds);
}
