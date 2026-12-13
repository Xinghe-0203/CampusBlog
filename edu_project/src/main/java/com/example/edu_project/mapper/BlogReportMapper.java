package com.example.edu_project.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.edu_project.entity.BlogReport;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 举报 Mapper 接口
 */
@Mapper
public interface BlogReportMapper extends BaseMapper<BlogReport> {
    @Update("UPDATE sys_user SET id = id WHERE id = #{id} AND is_deleted = 0")
    void lockReportedUser(@Param("id") Long id);

    // SQLite 在读取前取得写入许可；其他引擎只锁定当前举报行。
    @Update("UPDATE blog_report SET id = id WHERE id = #{id} AND is_deleted = 0")
    void lockDecision(@Param("id") Long id);

    // MySQL 在 REPEATABLE READ 下使用当前读，避免锁定目标前提前建立旧快照。
    @Select("""
            <script>
            SELECT id, reporter_id, reported_user_id, target_type, target_id, status
            FROM blog_report WHERE id = #{id} AND is_deleted = 0
            <if test="_databaseId == 'mysql'">FOR UPDATE</if>
            </script>
            """)
    BlogReport decisionTarget(@Param("id") Long id);
}
