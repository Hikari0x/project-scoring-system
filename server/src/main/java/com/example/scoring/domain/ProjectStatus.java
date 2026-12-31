package com.example.scoring.domain;

/**
 * 提交物状态（原"项目状态"；v1.32 任务制改造后提交物状态跟随所属任务生命周期）：
 * SUBMITTED   已提交，等待评分开始（任务处于 PUBLISHED/SUBMIT_CLOSED 阶段）
 * SCORING     评分中（任务进入 SCORING，其他学生可打分，F 保密）
 * FINISHED    已结束（任务 FINISHED，F 冻结公布，结算 u）
 * 历史库中的 IMPORTED/IN_REVIEW/PENDING 由 DataInitializer 迁移为 SUBMITTED。
 */
public enum ProjectStatus {
    SUBMITTED,
    SCORING,
    FINISHED
}
