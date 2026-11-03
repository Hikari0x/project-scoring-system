package com.example.scoring.dto;

import java.util.List;

/**
 * 评分模板视图：模板 + 维度与权重列表。
 */
public record TemplateView(Long id, String name, List<TemplateItemView> items) {
}
