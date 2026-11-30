package com.example.one_stop_network.evaluation.grade.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class GpaCalculatorTest {
    @Test void fivePointScaleAndAcademicConversion() {
        assertEquals(new BigDecimal("4.00"), GpaCalculator.gradePoint(new BigDecimal("90")));
        assertEquals(new BigDecimal("5.00"), GpaCalculator.gradePoint(new BigDecimal("100")));
        assertEquals(new BigDecimal("0.00"), GpaCalculator.gradePoint(new BigDecimal("59.9")));
        assertEquals(new BigDecimal("0.00"), GpaCalculator.gradePoint(new BigDecimal("50")));

        BigDecimal credits = new BigDecimal("7.00");
        BigDecimal scoreSum = new BigDecimal("600.00"); // 90*4 + 80*3
        BigDecimal pointSum = new BigDecimal("25.00"); // 4*4 + 3*3
        BigDecimal average = GpaCalculator.weightedAverage(scoreSum, credits);
        assertEquals(new BigDecimal("85.7143"), average);
        assertEquals(new BigDecimal("3.5714"), GpaCalculator.weightedGpa(pointSum, credits));
        assertEquals(new BigDecimal("38.5714"), GpaCalculator.academicScore(average));
    }

    @Test void zeroCreditsNeverDivideByZero() {
        assertEquals(new BigDecimal("0.0000"), GpaCalculator.weightedAverage(BigDecimal.TEN, BigDecimal.ZERO));
        assertEquals(new BigDecimal("0.0000"), GpaCalculator.weightedGpa(BigDecimal.TEN, BigDecimal.ZERO));
    }
}
