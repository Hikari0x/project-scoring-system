package com.example.scoring.domain;

/**
 * 项目状态枚举（含发布把关）：
 * IMPORTED  已导入（Git clone 成功，未评测）
 * IN_REVIEW 管理员内部评测中
 * PENDING   已发布到测试列表（评测≥60分），待开启评分
 * SCORING   评分中（用户可打分，F 保密）
 * FINISHED  已结束（关闭评分，F 冻结，计算 u）
 */
public enum ProjectStatus {
    IMPORTED,
    IN_REVIEW,
    PENDING,
    SCORING,
    FINISHED
}
