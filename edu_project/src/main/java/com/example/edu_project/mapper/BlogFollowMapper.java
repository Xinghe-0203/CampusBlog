package com.example.edu_project.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.edu_project.entity.BlogFollow;
import com.example.edu_project.entity.SysUser;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 关注关系 Mapper 接口
 */
@Mapper
public interface BlogFollowMapper extends BaseMapper<BlogFollow> {
    @Update("UPDATE sys_user SET id = id WHERE id = #{id} AND is_deleted = 0")
    void lockUser(@Param("id") Long id);

    @Select("""
            <script>
            SELECT u.id, u.username, u.nickname, u.avatar, u.cover_image, u.bio, u.status,
                   u.follower_count, u.following_count, u.create_time, u.update_time
            FROM blog_follow f JOIN sys_user u ON
            <choose>
              <when test="followers">u.id = f.follower_id WHERE f.following_id = #{userId}</when>
              <otherwise>u.id = f.following_id WHERE f.follower_id = #{userId}</otherwise>
            </choose>
            AND f.is_deleted = 0 AND u.is_deleted = 0 AND (u.status = 1 OR u.status IS NULL)
            ORDER BY f.create_time DESC, f.id DESC
            </script>
            """)
    java.util.List<SysUser> members(@Param("page") Page<SysUser> page,
                                    @Param("userId") Long userId, @Param("followers") boolean followers);

    /**
     * 逻辑删除记录（用于解决软删除+唯一约束冲突问题）
     */
    @Update("UPDATE blog_follow SET is_deleted = 1 WHERE id = #{id} AND is_deleted = 0")
    int logicalDeleteById(@Param("id") Long id);

    @Update("UPDATE blog_follow SET is_deleted = 0, create_time = #{now} WHERE id = #{id} AND is_deleted = 1")
    int logicalRestoreById(@Param("id") Long id, @Param("now") LocalDateTime now);

    /**
     * 绕过 @TableLogic 查询任意状态的关注记录（兼容 is_deleted = 0、1 和 NULL）
     */
    @Select("SELECT * FROM blog_follow WHERE follower_id = #{followerId} AND following_id = #{followingId} LIMIT 1")
    BlogFollow selectRawByFollowerAndFollowing(@Param("followerId") Long followerId, @Param("followingId") Long followingId);
}
