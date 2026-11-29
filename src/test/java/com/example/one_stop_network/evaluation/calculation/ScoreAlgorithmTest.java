package com.example.one_stop_network.evaluation.calculation;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.example.one_stop_network.evaluation.calculation.CalculationSource.*;
class ScoreAlgorithmTest {
    private ApprovedRecord record(long id,Category category,String value){return new ApprovedRecord(id,category,new BigDecimal(value));}
    @Test void exactWeightsAndDuplicateRecordDoNotAccumulate() {
        List<ApprovedRecord> records=new ArrayList<>();
        long id=0;for(Category c:Category.values()) records.add(record(++id,c,"100"));
        records.add(records.get(0));
        var score=ScoreAlgorithm.calculate(records);
        assertEquals(new BigDecimal("100.0000"),score.total());assertEquals(5,score.recordIds().size());
        assertEquals(new BigDecimal("0.0055"),ScoreAlgorithm.calculate(List.of(record(1,Category.ACADEMIC,"0.01"))).total());
    }
    @Test void withdrawalAndChangedApprovedScoreRebuildFromZero() {
        assertEquals(new BigDecimal("11.0000"),ScoreAlgorithm.calculate(List.of(record(1,Category.ACADEMIC,"20"))).total());
        assertEquals(new BigDecimal("5.5000"),ScoreAlgorithm.calculate(List.of(record(1,Category.ACADEMIC,"10"))).total());
        assertEquals(new BigDecimal("0.0000"),ScoreAlgorithm.calculate(List.of()).total());
    }
    @Test void approvedPenaltyDeductsFromCategoryAndWeightedTotal() {
        assertEquals(new BigDecimal("-0.4000"),ScoreAlgorithm.calculate(List.of(record(1,Category.MORAL,"-2"))).total());
    }
    @Test void conflictingDuplicateFailsInsteadOfSilentlyUsingStaleScore() {
        assertThrows(IllegalArgumentException.class,()->ScoreAlgorithm.calculate(List.of(record(1,Category.MORAL,"1"),record(1,Category.MORAL,"2"))));
    }
    @Test void midnightWindowUsesYesterdayCalendarBoundaries() {
        Instant[] range=CalculationTriggers.previousDay(Instant.parse("2026-11-28T16:15:00Z"),ZoneId.of("Asia/Shanghai"));
        assertEquals(Instant.parse("2026-11-27T16:00:00Z"),range[0]);assertEquals(Instant.parse("2026-11-28T16:00:00Z"),range[1]);
    }
}
