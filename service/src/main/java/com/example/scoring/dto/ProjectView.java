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
 * - runnable：是否有可运行源码（演示项目无源码时前端隐藏"运行测试"入口）；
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
        ProjectStatus status,
        String publisherName,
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
