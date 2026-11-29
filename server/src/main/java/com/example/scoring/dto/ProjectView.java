package com.example.scoring.dto;

import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.RunStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 项目视图（角色感知）：
 * - F：已结束（FINISHED）一律公布；评分中（SCORING）教师始终可见，学生仅在
 *   本人已提交该项目评分后可见（对应实操手册"提交后实时显示当前 F"，未提交者仍不可见，防照抄）；
 * - reviewScore / reviewNote / runCommand：仅教师可见（服务层按角色置空）；
 * - runnable：是否支持在线运行（run_command 非空；移动端/桌面/游戏等识别不出可运行栈的项目为 false，
 *   前端隐藏运行入口，评分证据转向 README/演示链接）；
 * - demoUrl：演示材料链接（所有登录用户可见，学生端展示"观看演示"）；
 * - templateItems：项目维度快照（打分表单用）。
 * 序列化策略：@JsonInclude(NON_NULL) —— 用户视角的评测分、启动命令、未公开的 F
 * 等字段直接不出现在响应中（彻底隐藏，而非值为 null），评分截止时间为空（不限时）同理省略。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProjectView(
        Long id,
        String title,
        String description,
        String repoUrl,
        String demoUrl,
        ProjectStatus status,
        String publisherName,
        Long publisherId,
        String reviewerName,
        LocalDateTime createdAt,
        LocalDateTime closedAt,
        LocalDateTime scoringDeadline,
        long n,
        Double F,
        RunStatus runStatus,
        Integer runPort,
        Long templateId,
        List<TemplateItemView> templateItems,
        Double reviewScore,
        String reviewNote,
        String runCommand,
        boolean runnable,
        boolean builtin) {
}
