package com.example.one_stop_network.evaluation.calculation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import static com.example.one_stop_network.evaluation.calculation.CalculationSource.*;

/** Rebuild from the current approved snapshot; never increment an earlier result. */
public final class ScoreAlgorithm {
    private ScoreAlgorithm() { }
    public record Score(Map<Category, BigDecimal> items, BigDecimal total, Set<Long> recordIds) { }
    public static Score calculate(List<ApprovedRecord> records) {
        Map<Category, BigDecimal> sums = new EnumMap<>(Category.class);
        for (Category c : Category.values()) sums.put(c, BigDecimal.ZERO);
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
        int[] weights = {20, 55, 9, 8, 8};
        BigDecimal total = BigDecimal.ZERO;
        for (Category c : Category.values()) total = total.add(sums.get(c).multiply(BigDecimal.valueOf(weights[c.ordinal()])).movePointLeft(2));
        return new Score(Map.copyOf(sums), total.setScale(4, RoundingMode.HALF_UP), Set.copyOf(unique.keySet()));
    }
}
