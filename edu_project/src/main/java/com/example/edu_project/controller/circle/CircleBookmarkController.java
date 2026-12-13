package com.example.edu_project.controller.circle;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.edu_project.annotation.RequiresAuth;
import com.example.edu_project.common.result.Result;
import com.example.edu_project.service.circle.CircleBookmarkService;
import com.example.edu_project.utils.SecurityUtils;
import com.example.edu_project.vo.circle.CirclePostVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "校园圈收藏")
@RestController
@RequestMapping("/circle/bookmarks")
@RequiredArgsConstructor
@Validated
public class CircleBookmarkController {
    private final CircleBookmarkService bookmarks;

    @RequiresAuth
    @Operation(summary = "按收藏时间倒序列出我仍可查看的动态")
    @GetMapping
    public Result<IPage<CirclePostVO>> page(
            @RequestParam(defaultValue = "1") @Min(1) int pageNum,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize) {
        return Result.success(bookmarks.page(SecurityUtils.getCurrentUserId(), pageNum, pageSize));
    }

    @RequiresAuth
    @Operation(summary = "返回这批动态中我已收藏且仍可查看的 ID")
    @GetMapping("/status")
    public Result<List<Long>> status(
            @RequestParam @Size(min = 1, max = 100) List<@NotNull @Positive Long> postIds) {
        return Result.success(bookmarks.status(SecurityUtils.getCurrentUserId(), postIds));
    }

    @RequiresAuth
    @Operation(summary = "收藏动态，重复请求不会改变顺序")
    @PutMapping("/{postId}")
    public Result<Boolean> save(@PathVariable @Positive Long postId) {
        bookmarks.save(SecurityUtils.getCurrentUserId(), postId);
        return Result.success(true);
    }

    @RequiresAuth
    @Operation(summary = "取消收藏，允许清理已不可见的收藏")
    @DeleteMapping("/{postId}")
    public Result<Boolean> remove(@PathVariable @Positive Long postId) {
        bookmarks.remove(SecurityUtils.getCurrentUserId(), postId);
        return Result.success(false);
    }
}
