package com.example.edu_project.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Constants;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.edu_project.entity.CirclePost;
import com.example.edu_project.entity.Topic;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 话题表 Mapper 接口
 * 【数据库兼容】MySQL/SQLite - 自定义 SQL 已移至 TopicMapper.xml
 */
@Mapper
public interface TopicMapper extends BaseMapper<Topic> {

    Page<Topic> discover(Page<Topic> page, @Param(Constants.WRAPPER) LambdaQueryWrapper<CirclePost> visibility,
                         @Param("topicId") Long topicId, @Param("pattern") String pattern);

    int incrementPostCount(@Param("topicId") Long topicId);

    int decrementPostCount(@Param("topicId") Long topicId);

    int incrementTrendingScore(@Param("topicId") Long topicId, @Param("score") int score);

    void recalculateAllTrendingScore();

    void recalculateAllPostCount();
}
