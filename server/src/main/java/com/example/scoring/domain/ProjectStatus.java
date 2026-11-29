package com.example.scoring.domain;

/**
 * 项目状态枚举（含发布把关）：
 * IMPORTED        已导入（教师 Git clone 成功，未评测）
 * IN_REVIEW       教师内部评测中
 * AWAITING_REVIEW 学生提交，待教师/管理员审核（v1.22；审核打分不阻断发布）
 * REJECTED        审核驳回（附原因，学生可重新提交，v1.22）
 * PENDING         已发布到测试列表，待开启评分
 * SCORING         评分中（用户可打分，F 保密）
 * FINISHED        已结束（关闭评分，F 冻结，计算 u）
 */
public enum ProjectStatus {
    IMPORTED,
    IN_REVIEW,
    AWAITING_REVIEW,
    REJECTED,
    PENDING,
    SCORING,
    FINISHED
}
