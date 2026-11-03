package com.example.scoring.dto;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 提交/更新评分请求：项目 id + 维度分值列表（必须覆盖项目全部维度）。
 * 同一用户对同一项目唯一，重复提交为更新（由后端以当前登录用户为准）。
 */
public record SubmitScoreRequest(
        @NotNull(message = "项目 id 不能为空") Long projectId,
        @NotNull(message = "打分不能为空") List<ScoreItemRequest> items) {
}
