package com.example.edu_project.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.edu_project.entity.CircleLike;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 校友圈点赞 Mapper
 */
@Mapper
public interface CircleLikeMapper extends BaseMapper<CircleLike> {
    /**
     * 逻辑删除记录（用于解决软删除+唯一约束冲突问题）
     */
    @Update("UPDATE blog_circle_like SET is_deleted = 1 WHERE id = #{id} AND is_deleted = 0")
    int logicalDeleteById(@Param("id") Long id);

    @Update("UPDATE blog_circle_like SET is_deleted = 0 WHERE user_id = #{userId} "
            + "AND post_id = #{postId} AND is_deleted = 1")
    int restore(@Param("userId") Long userId, @Param("postId") Long postId);

    /**
     * 根据动态ID删除所有点赞记录（逻辑删除）
     */
    @Update("UPDATE blog_circle_like SET is_deleted = 1 WHERE post_id = #{postId}")
    int logicalDeleteByPostId(@Param("postId") Long postId);
}
