package com.example.scoring.dto;

/**
 * 我的累计准确度概览：参与已结束项目数 + 累计准确度。
 */
public record MySummary(long count, Double accuracy) {
}
