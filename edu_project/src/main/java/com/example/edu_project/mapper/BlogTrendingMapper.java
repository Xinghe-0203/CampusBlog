package com.example.edu_project.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.edu_project.entity.BlogTrending;
import com.example.edu_project.vo.content.HotPostVO;
import com.example.edu_project.vo.content.HotTagVO;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface BlogTrendingMapper extends BaseMapper<BlogTrending> {

    /** Narrow sort key for the combined board, not a post or an API response. */
    @Data
    class RankedItem {
        private Integer kind;
        private Long id;
        private Double score;
        private Long viewCount;
        private Integer likeCount;
        private Integer commentCount;
    }

    Page<HotPostVO> selectHotPosts(Page<HotPostVO> page, @Param("start") LocalDate start,
                                   @Param("end") LocalDate end);

    Page<RankedItem> selectRanks(Page<RankedItem> page, @Param("start") LocalDate start,
                                 @Param("end") LocalDate end);

    List<HotTagVO> selectHotTags();

    void upsertBatch(@Param("snapshots") List<BlogTrending> snapshots);
}
