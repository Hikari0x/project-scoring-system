package com.example.scoring.algorithm;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * 双向评分核心算法（与前端 client/src/lib/score.js 完全对齐）：
 *   维度加权总分 S = round( Σ(vᵢ × wᵢ) / 100 , 1 )      vᵢ 维度分 0~100，wᵢ 权重百分比整数
 *   项目最终成绩  F = round( ΣSⱼ / n , 1 )               全部用户加权总分平均，保留 1 位小数
 *   用户准确度    u = max(0, 100 − |Sᵢ − F|)
 *   累计准确度     = round( Σuⱼ / m , 1 )
 *
 * 保留 1 位小数采用 HALF_UP（四舍五入），与前端 Math.round 对正数行为一致；
 * 无数据返回 null，不显示 NaN。
 */
public final class ScoreCalculator {

    private ScoreCalculator() {
    }

    /**
     * 维度加权总分。dimensionScores 的 value 为 0~100，weight 为百分比整数（如 30）。
     */
    public static double weightedTotal(List<DimensionScore> dimensionScores) {
        double sum = 0;
        for (DimensionScore d : dimensionScores) {
            sum += (double) d.value() * d.weight();
        }
        return roundHalfUp(sum, 100, 1);
    }

    /**
     * 项目最终成绩 F。无评分返回 null。
     *
     * @param scores 该项目所有用户的加权总分
     */
    public static Double finalScore(List<Double> scores) {
        if (scores == null || scores.isEmpty()) {
            return null;
        }
        double sum = 0;
        for (Double s : scores) {
            if (s != null) {
                sum += s;
            }
        }
        return roundHalfUp(sum, scores.size(), 1);
    }

    /**
     * 用户对某项目的准确度 u。F 为空返回 null。
     */
    public static Double userAccuracy(double myScore, Double f) {
        if (f == null) {
            return null;
        }
        return Math.max(0.0, 100.0 - Math.abs(myScore - f));
    }

    /**
     * 缺评评委的项目准确度（v1.27）：截止时间到仍未评分的应评评委，该项目 u 记 0 分。
     * 与 userAccuracy 并列为唯一权威，三端展示一致（Web score.js / 鸿蒙只展示后端下发值）。
     */
    public static double unscoredAccuracy() {
        return 0.0;
    }

    /**
     * 用户累计准确度 = 参与的所有已结束项目 u 的均值。空列表返回 null。
     */
    public static Double cumulativeAccuracy(List<Double> uList) {
        if (uList == null || uList.isEmpty()) {
            return null;
        }
        double sum = 0;
        for (Double u : uList) {
            if (u != null) {
                sum += u;
            }
        }
        return roundHalfUp(sum, uList.size(), 1);
    }

    /**
     * 四舍五入保留 precision 位小数（HALF_UP）。
     */
    private static double roundHalfUp(double value, int divisor, int precision) {
        return BigDecimal.valueOf(value)
                .divide(BigDecimal.valueOf(divisor), precision, RoundingMode.HALF_UP)
                .doubleValue();
    }

    /**
     * 单个维度分与权重。
     */
    public record DimensionScore(int value, int weight) {
    }
}
