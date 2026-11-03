package com.example.scoring.dto;

/**
 * 用户视角的我的维度分：维度名 + 分值。
 */
public record MyDimensionItem(String dimensionName, int value) {
}
