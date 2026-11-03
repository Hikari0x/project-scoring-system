package com.example.scoring.dto;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 管理员内部评测请求：按项目维度快照逐维度打分 + 评测意见。
 * 总分 ≥60 发布到测试列表，<60 驳回可重评。
 */
public record ReviewRequest(
        @NotNull(message = "评测打分不能为空") List<ScoreItemRequest> items,
        String note) {
}
