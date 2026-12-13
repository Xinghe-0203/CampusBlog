package com.example.edu_project.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Constants;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.edu_project.entity.CirclePost;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface CircleBookmarkMapper {
    // 仅拼接由服务端 CircleVisibility 构造的 MyBatis Plus 条件；所有 ID 仍走参数绑定。
    // 别名只用于收藏表，动态表名和列名与 CircleVisibility 保持一致。
    @Select("""
            SELECT b.post_id
            FROM blog_circle_bookmark b
            JOIN blog_circle_post ON blog_circle_post.id = b.post_id AND blog_circle_post.is_deleted = 0
            WHERE b.owner_id = #{ownerId} AND ${ew.sqlSegment}
            ORDER BY b.bookmark_id DESC
            """)
    List<Long> visibleIds(Page<Long> page, @Param("ownerId") Long ownerId,
                          @Param(Constants.WRAPPER) LambdaQueryWrapper<CirclePost> scope);

    @Insert("""
            INSERT INTO blog_circle_bookmark (owner_id, post_id)
            SELECT #{ownerId}, #{postId}
            WHERE NOT EXISTS (
                SELECT 1 FROM blog_circle_bookmark WHERE owner_id = #{ownerId} AND post_id = #{postId}
            )
            """)
    int addIfAbsent(@Param("ownerId") Long ownerId, @Param("postId") Long postId);

    @Delete("DELETE FROM blog_circle_bookmark WHERE owner_id = #{ownerId} AND post_id = #{postId}")
    int remove(@Param("ownerId") Long ownerId, @Param("postId") Long postId);
}
