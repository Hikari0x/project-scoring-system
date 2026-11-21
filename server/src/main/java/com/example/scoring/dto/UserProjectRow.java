package com.example.scoring.dto;

import com.example.scoring.domain.ProjectStatus;

import java.util.List;

/**
 * “我的得分”页单行：项目 + 我的维度明细/加权总分 + 项目成绩 F + 我的准确度 u。
 * F 仅在项目已结束（FINISHED）后公布；u 仅对已结束项目可计算。
 */
public record UserProjectRow(
        Long projectId,
        String title,
        ProjectStatus status,
        Double myTotal,
        List<MyDimensionItem> items,
        Double F,
        Double u) {
}
