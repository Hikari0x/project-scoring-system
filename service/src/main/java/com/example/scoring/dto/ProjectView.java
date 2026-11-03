package com.example.scoring.dto;

import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.RunStatus;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 项目视图（角色感知）：
 * - F：评分中（SCORING）一律 null（保密）；管理员与用户一致；
 * - reviewScore / reviewNote / runCommand：仅管理员可见（服务层按角色置空）；
 * - templateItems：项目维度快照（打分表单用）。
 */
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
        boolean builtin) {
}
