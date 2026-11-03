package com.example.scoring.dto;

import java.time.LocalDateTime;

/**
 * 开启评分请求（二选一）：
 * - deadline 非空：限时评分，截止时间必须晚于当前时间，到期自动结束（F 冻结公布）；
 * - deadline 为空（null）：不限时评分，持续进行，由管理员手动关闭才结束。
 * 已结束（FINISHED）的项目可重新开启评分。
 */
public record OpenScoringRequest(LocalDateTime deadline) {
}
