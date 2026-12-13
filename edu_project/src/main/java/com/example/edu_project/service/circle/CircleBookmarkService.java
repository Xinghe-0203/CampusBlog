package com.example.edu_project.service.circle;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.edu_project.vo.circle.CirclePostVO;

import java.util.List;

/** 动态收藏仅属于当前用户，不构成点赞、关注或对作者的通知。 */
public interface CircleBookmarkService {
    IPage<CirclePostVO> page(Long ownerId, int pageNum, int pageSize);

    List<Long> status(Long ownerId, List<Long> postIds);

    void save(Long ownerId, Long postId);

    void remove(Long ownerId, Long postId);
}
