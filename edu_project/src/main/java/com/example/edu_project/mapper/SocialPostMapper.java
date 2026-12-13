package com.example.edu_project.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/** 以文章为粒度串行化互动；先于任何快照查询执行，锁随写事务释放。 */
@Mapper
public interface SocialPostMapper {
    @Update("UPDATE blog_post SET id = id WHERE id = #{id} AND is_deleted = 0")
    void lockPost(@Param("id") Long postId);

    @Update("""
            UPDATE blog_post SET id = id
            WHERE id = (SELECT post_id FROM blog_comment WHERE id = #{id} AND is_deleted = 0)
            """)
    void lockForComment(@Param("id") Long commentId);
}
