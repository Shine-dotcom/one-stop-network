package com.example.one_stop_network.evaluation.grade.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/**
 * 绩点与综测学业换算规则（5 分制）：
 * - 百分制成绩 ≥60：绩点 = (成绩 - 50) / 10，最高 5.00；低于 60 记 0；
 * - 五级制成绩先换算为百分制：优秀 95、良好 85、中等 75、及格 65、不及格 50，
 *   因此对应绩点为 4.5 / 3.5 / 2.5 / 1.5 / 0（与教务系统“平均学分绩点”口径一致）；
 * - 学分加权平均绩点 = Σ(课程绩点 × 学分) / Σ学分；
 * - 学分加权平均分 = Σ(成绩 × 学分) / Σ学分；
 * - 综测智育“考试课程分” = 加权平均分 × 45%。
 */
public final class GpaCalculator {
    public static final BigDecimal ACADEMIC_FACTOR = new BigDecimal("0.45");
    /** 五级制成绩对应的百分制分数，换算后按 (成绩-50)/10 得到 4.5/3.5/2.5/1.5/0。 */
    public static final Map<String, BigDecimal> WORD_SCORES = Map.of(
            "优秀", new BigDecimal("95"),
            "良好", new BigDecimal("85"),
            "中等", new BigDecimal("75"),
            "及格", new BigDecimal("65"),
            "合格", new BigDecimal("60"),
            "不及格", new BigDecimal("50"),
            "不合格", new BigDecimal("50"));
    private static final BigDecimal PASS = new BigDecimal("60");
    private static final BigDecimal FIFTY = new BigDecimal("50");
    private static final BigDecimal TEN = BigDecimal.TEN;
    private static final BigDecimal MAX_GPA = new BigDecimal("5.00");

    private GpaCalculator() {}

    /** 识别五级制/两级制成绩文字；无法识别时返回 null。先精确匹配，再兼容“优秀（95）”这类写法。 */
    public static BigDecimal wordScore(String text) {
        if (text == null) return null;
        String cleaned = text.trim();
        if (cleaned.isEmpty()) return null;
        BigDecimal exact = WORD_SCORES.get(cleaned);
        if (exact != null) return exact.setScale(2, RoundingMode.HALF_UP);
        for (Map.Entry<String, BigDecimal> entry : WORD_SCORES.entrySet()) {
            if (cleaned.contains(entry.getKey())) return entry.getValue().setScale(2, RoundingMode.HALF_UP);
        }
        return null;
    }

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
