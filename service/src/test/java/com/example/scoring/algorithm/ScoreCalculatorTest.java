package com.example.scoring.algorithm;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 双向评分算法单测（维度加权版），用例与前端 test/score.test.js 完全对齐。
 */
class ScoreCalculatorTest {

    // ---- weightedTotal：维度分 × 权重 / 100 ----
    @Test
    void weightedTotal_docExample() {
        // 通用Web模板：功能90×30 + UI80×20 + 代码70×20 + 文档85×15 + 创新75×15 = 8100/100 = 81.0
        double total = ScoreCalculator.weightedTotal(List.of(
                new ScoreCalculator.DimensionScore(90, 30),
                new ScoreCalculator.DimensionScore(80, 20),
                new ScoreCalculator.DimensionScore(70, 20),
                new ScoreCalculator.DimensionScore(85, 15),
                new ScoreCalculator.DimensionScore(75, 15)));
        assertEquals(81.0, total);
    }

    @Test
    void weightedTotal_roundHalfUp() {
        // 90×30 + 91×20 + 92×50 = 2700+1820+4600 = 9120/100 = 91.2
        assertEquals(91.2, ScoreCalculator.weightedTotal(List.of(
                new ScoreCalculator.DimensionScore(90, 30),
                new ScoreCalculator.DimensionScore(91, 20),
                new ScoreCalculator.DimensionScore(92, 50))));
        // 85×50 + 86×50 = 8550/100 = 85.5
        assertEquals(85.5, ScoreCalculator.weightedTotal(List.of(
                new ScoreCalculator.DimensionScore(85, 50),
                new ScoreCalculator.DimensionScore(86, 50))));
    }

    @Test
    void weightedTotal_singleDimension() {
        assertEquals(60.0, ScoreCalculator.weightedTotal(List.of(
                new ScoreCalculator.DimensionScore(60, 100))));
    }

    // ---- finalScore（double 列表）----
    @Test
    void finalScore_fiveScores() {
        assertEquals(86.0, ScoreCalculator.finalScore(List.of(85.0, 90.0, 80.0, 88.0, 87.0)));
    }

    @Test
    void finalScore_roundHalfUp() {
        assertEquals(86.0, ScoreCalculator.finalScore(List.of(85.0, 86.0, 87.0))); // 258/3=86
        assertEquals(90.5, ScoreCalculator.finalScore(List.of(90.0, 91.0)));       // 181/2=90.5
        // 恰为 x.05 → 进位：86.05 → 86.1（19×86 + 87 = 1721，/20 = 86.05）
        List<Double> scores = new java.util.ArrayList<>();
        for (int i = 0; i < 19; i++) {
            scores.add(86.0);
        }
        scores.add(87.0);
        assertEquals(86.1, ScoreCalculator.finalScore(scores));
    }

    @Test
    void finalScore_noScore() {
        assertNull(ScoreCalculator.finalScore(List.of()));
        assertNull(ScoreCalculator.finalScore(null));
    }

    @Test
    void finalScore_singleScore() {
        assertEquals(72.0, ScoreCalculator.finalScore(List.of(72.0)));
    }

    // ---- userAccuracy ----
    @Test
    void userAccuracy_equalF() {
        assertEquals(100.0, ScoreCalculator.userAccuracy(86.0, 86.0));
    }

    @Test
    void userAccuracy_offByOne() {
        assertEquals(99.0, ScoreCalculator.userAccuracy(85.0, 86.0));
    }

    @Test
    void userAccuracy_offByFour() {
        assertEquals(96.0, ScoreCalculator.userAccuracy(90.0, 86.0));
    }

    @Test
    void userAccuracy_floorZero() {
        assertEquals(0.0, ScoreCalculator.userAccuracy(0.0, 101.0));
        assertEquals(0.0, ScoreCalculator.userAccuracy(20.0, 120.0));
    }

    @Test
    void userAccuracy_normal() {
        assertEquals(34.0, ScoreCalculator.userAccuracy(20.0, 86.0)); // 100-66
    }

    @Test
    void userAccuracy_nullF() {
        assertNull(ScoreCalculator.userAccuracy(85.0, null));
    }

    // ---- cumulativeAccuracy ----
    @Test
    void cumulativeAccuracy_example() {
        assertEquals(98.0, ScoreCalculator.cumulativeAccuracy(List.of(99.0, 97.0)));
    }

    @Test
    void cumulativeAccuracy_empty() {
        assertNull(ScoreCalculator.cumulativeAccuracy(List.of()));
    }

    // ---- 文档数值示例核对 ----
    @Test
    void docExample_project1() {
        Double f = ScoreCalculator.finalScore(List.of(85.0, 90.0, 80.0, 88.0, 87.0));
        assertEquals(86.0, f);
        assertEquals(99.0, ScoreCalculator.userAccuracy(85.0, f));
        assertEquals(96.0, ScoreCalculator.userAccuracy(90.0, f));
        assertEquals(94.0, ScoreCalculator.userAccuracy(80.0, f));
        assertEquals(98.0, ScoreCalculator.userAccuracy(88.0, f));
        assertEquals(99.0, ScoreCalculator.userAccuracy(87.0, f));
    }

    @Test
    void docExample_cumulative() {
        assertEquals(98.0, ScoreCalculator.cumulativeAccuracy(List.of(99.0, 97.0)));
        assertEquals(96.5, ScoreCalculator.cumulativeAccuracy(List.of(94.0, 99.0)));
        assertEquals(96.0, ScoreCalculator.cumulativeAccuracy(List.of(96.0)));
    }
}
