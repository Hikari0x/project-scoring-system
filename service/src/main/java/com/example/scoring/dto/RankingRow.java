package com.example.scoring.dto;

/**
 * 全员得分排名行：按累计准确度降序，并列时参与项目数多者靠前。
 */
public record RankingRow(Long id, String name, long count, Double accuracy) {
}
