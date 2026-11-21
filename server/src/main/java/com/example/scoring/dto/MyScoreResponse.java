package com.example.scoring.dto;

import java.util.List;

/**
 * “我的得分”页完整响应：历史行 + 概览。
 */
public record MyScoreResponse(List<UserProjectRow> rows, MySummary summary) {
}
