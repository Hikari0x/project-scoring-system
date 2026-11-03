package com.example.scoring.dto;

/**
 * 模板维度行：维度名 + 权重（百分比整数）。
 */
public record TemplateItemView(Long id, String dimensionName, int weight) {
}
