package com.example.edu_project.dto.circle;

import com.example.edu_project.common.exception.BusinessException;

/** 推荐流筛选项，分页、可见性及排序均在数据库执行。 */
public record CircleFeedQuery(int pageNum, int pageSize, Long topicId, String keyword, String sort) {
    public CircleFeedQuery {
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) throw new BusinessException(400, "分页参数无效");
        if (topicId != null && topicId < 1) throw new BusinessException(400, "话题 ID 无效");
        keyword = keyword == null ? "" : keyword.strip();
        if (keyword.length() > 200) throw new BusinessException(400, "搜索关键词不能超过200字符");
        if (!"hot".equals(sort) && !"latest".equals(sort)) throw new BusinessException(400, "仅支持最新或热门排序");
    }
}
