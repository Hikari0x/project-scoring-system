package com.example.scoring.domain;

/**
 * 用户角色（面向高校项目评分场景）：
 * - TEACHER 教师：发布/评测项目、开启与关闭评分、查看评分明细与排名、管理教师账号；
 * - STUDENT 学生：登录后对进行中的项目评分，查看本人得分与准确度。
 *
 * 说明：历史数据中的 ADMIN/USER 由 DataInitializer#migrateLegacyRoles 在启动时自动迁移为 TEACHER/STUDENT。
 */
public enum UserRole {
    TEACHER,
    STUDENT
}
