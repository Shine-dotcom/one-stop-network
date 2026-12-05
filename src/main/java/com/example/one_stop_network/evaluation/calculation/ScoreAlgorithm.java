package com.example.one_stop_network.evaluation.calculation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import static com.example.one_stop_network.evaluation.calculation.CalculationSource.*;

/** Rebuild from the current approved snapshot; never increment an earlier result. */
public final class ScoreAlgorithm {
    private ScoreAlgorithm() { }
    public record Score(Map<Category, BigDecimal> items, BigDecimal total, Set<Long> recordIds) { }

    /**
     * 政策基本分（《学生综合素质测评实施办法（2026年8月修订））》：
     * 德育 12 分、身心 3 分、美育 2 分、劳育 2 分；智育没有基本分，由考试课程分构成。
     * 没有扣分/加分时，这些基本分直接计入各分项，因此学生默认就有底分。
     */
    public static final Map<Category, BigDecimal> BASE_SCORES = Map.of(
            Category.MORAL, new BigDecimal("12"),
            Category.PHYSICAL, new BigDecimal("3"),
            Category.AESTHETIC, new BigDecimal("2"),
            Category.LABOR, new BigDecimal("2"));

    /**
     * 各分项满分，也是权重对应的分值：德育 20、智育 55（考试课程分 45 + 奖励 10）、
     * 身心 9、美育 8、劳育 8，五项合计 100，因此综测总分是百分制。
     */
    public static final Map<Category, BigDecimal> CAP_SCORES = Map.of(
            Category.MORAL, new BigDecimal("20"),
            Category.ACADEMIC, new BigDecimal("55"),
            Category.PHYSICAL, new BigDecimal("9"),
            Category.AESTHETIC, new BigDecimal("8"),
            Category.LABOR, new BigDecimal("8"));

    private static final int[] WEIGHTS = {20, 55, 9, 8, 8};

    public static Score calculate(List<ApprovedRecord> records) {
        return calculate(records, BASE_SCORES, BigDecimal.ZERO);
    }

    public static Score calculate(List<ApprovedRecord> records, BigDecimal academicBase) {
        return calculate(records, BASE_SCORES, academicBase);
    }

    /**
     * @param bases        各分项基本分（德育/身心/美育/劳育），智育基本分固定为 0
     * @param academicBase 智育考试课程分（成绩导入折算），没有成绩批次时传 0
     */
    public static Score calculate(List<ApprovedRecord> records, Map<Category, BigDecimal> bases, BigDecimal academicBase) {
        Map<Category, BigDecimal> sums = new EnumMap<>(Category.class);
        for (Category c : Category.values())
            sums.put(c, bases == null ? BigDecimal.ZERO : bases.getOrDefault(c, BigDecimal.ZERO));
        Map<Long, ApprovedRecord> unique = new HashMap<>();
        for (ApprovedRecord r : records) {
            if (r.recordId() == null || r.category() == null || r.score() == null)
                throw new IllegalArgumentException("Invalid approved score record");
            ApprovedRecord previous = unique.putIfAbsent(r.recordId(), r);
            if (previous != null) {
                if (previous.category() != r.category() || previous.score().compareTo(r.score()) != 0)
                    throw new IllegalArgumentException("Conflicting duplicate approved record: " + r.recordId());
                continue;
            }
            sums.merge(r.category(), r.score(), BigDecimal::add);
        }
        if (academicBase != null && academicBase.signum() != 0)
            sums.merge(Category.ACADEMIC, academicBase, BigDecimal::add);
        // 加权求和：各分项先按满分归一化（并按政策封顶），再乘权重；满分合计 100。
        BigDecimal total = BigDecimal.ZERO;
        for (Category c : Category.values()) {
            BigDecimal cap = CAP_SCORES.get(c);
            BigDecimal value = sums.get(c).min(cap);
            total = total.add(value.multiply(BigDecimal.valueOf(WEIGHTS[c.ordinal()]))
                    .divide(cap, 6, RoundingMode.HALF_UP));
        }
        // 分项原始分同样按政策封顶，避免公示里出现超过满分的单项。
        for (Category c : Category.values()) sums.put(c, sums.get(c).min(CAP_SCORES.get(c)));
        // 下限保护：允许扣分（负数）是政策要求，但总分不该出现负数——
        // 否则一条异常的巨大负分就能把学生总分打成 -250，公示和排名都会失真。
        if (total.signum() < 0) {
            total = BigDecimal.ZERO;
        }
        return new Score(Map.copyOf(sums), total.setScale(4, RoundingMode.HALF_UP), Set.copyOf(unique.keySet()));
    }
}
