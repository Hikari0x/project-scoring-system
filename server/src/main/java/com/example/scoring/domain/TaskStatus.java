package com.example.scoring.domain;

/**
 * 任务状态机（教师发布任务 → 学生提交 → 学生互评）：
 * DRAFT           草稿（仅教师可见，可自由修改时间）
 * PUBLISHED       已发布，接收提交（到 submit_deadline 截止）
 * SUBMIT_CLOSED   提交已截止，等待评分开始（scoring_start 通常等于 submit_deadline）
 * SCORING         评分中（仅此阶段可打分；到 scoring_deadline 自动冻结）
 * FINISHED        已结束（F 冻结公布，缺评者 u=0；教师可重开评分）
 */
public enum TaskStatus {
    DRAFT,
    PUBLISHED,
    SUBMIT_CLOSED,
    SCORING,
    FINISHED
}
