package com.example.scoring.dto;

/**
 * 管理员视角的评分明细行：维度名 + 分值。
 */
public record AdminScoreItem(String dimensionName, int value) {
}
