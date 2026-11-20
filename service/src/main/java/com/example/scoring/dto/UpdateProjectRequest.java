package com.example.scoring.dto;

/**
 * 教师编辑项目资料：字段级更新——请求里出现（含空串）即更新，null 表示不改。
 * demoUrl 传空串可清除；不可运行项目（移动端/桌面/游戏）的演示链接是核心评分证据。
 */
public record UpdateProjectRequest(
        String title,
        String description,
        String demoUrl) {
}
