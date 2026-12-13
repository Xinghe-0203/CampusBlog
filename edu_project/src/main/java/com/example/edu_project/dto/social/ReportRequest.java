package com.example.edu_project.dto.social;

import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 举报请求 DTO
 */
@Data
@Schema(description = "举报请求")
public class ReportRequest {

    @Schema(description = "举报目标类型：post=文章, circle_post=动态, comment=评论, user=用户", requiredMode = RequiredMode.REQUIRED)
    @NotBlank(message = "举报目标类型不能为空")
    @jakarta.validation.constraints.Pattern(regexp = "^(post|circle_post|comment|user)$", message = "举报目标类型必须是 post、circle_post、comment 或 user")
    private String targetType;

    @Schema(description = "举报目标ID", requiredMode = RequiredMode.REQUIRED)
    @NotNull(message = "举报目标ID不能为空")
    private Long targetId;

    @Schema(description = "举报原因", requiredMode = RequiredMode.REQUIRED)
    @NotBlank(message = "举报原因不能为空")
    @Size(max = 500, message = "举报原因不能超过500字符")
    private String reason;
}