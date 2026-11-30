package com.example.one_stop_network.evaluation.grade.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 绩点计算规则（默认 5 分制，可在后续替换为学校正式规则）：
 * - 百分制成绩 ≥60：绩点 = (成绩 - 50) / 10，最高 5.00；低于 60 记 0；
 * - 学分加权平均绩点 = Σ(课程绩点 × 学分) / Σ学分；
 * - 学分加权平均分 = Σ(成绩 × 学分) / Σ学分；
 * - 政策智育课程分 = 加权平均分 × 45%。
 */
public final class GpaCalculator {
    public static final BigDecimal ACADEMIC_FACTOR = new BigDecimal("0.45");
    private static final BigDecimal PASS = new BigDecimal("60");
    private static final BigDecimal FIFTY = new BigDecimal("50");
    private static final BigDecimal TEN = BigDecimal.TEN;
    private static final BigDecimal MAX_GPA = new BigDecimal("5.00");

    private GpaCalculator() {}

    public static BigDecimal gradePoint(BigDecimal score) {
        if (score == null) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (score.compareTo(PASS) < 0) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal point = score.subtract(FIFTY).divide(TEN, 2, RoundingMode.HALF_UP);
        return point.min(MAX_GPA);
    }

    public static BigDecimal weightedAverage(BigDecimal weightedScoreSum, BigDecimal totalCredits) {
        if (totalCredits == null || totalCredits.signum() <= 0) return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        return weightedScoreSum.divide(totalCredits, 4, RoundingMode.HALF_UP);
    }

    public static BigDecimal weightedGpa(BigDecimal weightedPointSum, BigDecimal totalCredits) {
        if (totalCredits == null || totalCredits.signum() <= 0) return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        return weightedPointSum.divide(totalCredits, 4, RoundingMode.HALF_UP);
    }

    public static BigDecimal academicScore(BigDecimal weightedAverage) {
        if (weightedAverage == null) return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        return weightedAverage.multiply(ACADEMIC_FACTOR).setScale(4, RoundingMode.HALF_UP);
    }
}
