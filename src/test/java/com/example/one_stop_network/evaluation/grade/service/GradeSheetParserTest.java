package com.example.one_stop_network.evaluation.grade.service;

import com.example.one_stop_network.common.exception.BizException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GradeSheetParserTest {
    private final GradeSheetParser parser = new GradeSheetParser();

    @Test void readsGeneratedWorkbookAndAppliesPolicyNotes() {
        List<List<String>> rows = List.of(
                List.of("学号", "姓名", "课程代码", "课程", "学分", "成绩", "备注"),
                List.of("20260001", "张三", "C1", "高等数学", "4", "90", ""),
                List.of("20260001", "张三", "C2", "大学英语", "3", "80", ""),
                List.of("20260002", "李四", "C3", "体育", "2", "", "免修"),
                List.of("20260003", "王五", "C4", "大学物理", "3", "abc", ""),
                List.of("20260001", "张三", "C1", "高等数学", "4", "90", "")
        );
        var parsed = parser.parse(new ByteArrayInputStream(GradeTemplateWriter.workbook(rows)));

        assertEquals(5, parsed.totalRows());
        assertEquals(3, parsed.rows().stream().filter(GradeSheetParser.ParsedRow::included).count());
        var first = parsed.rows().get(0);
        assertEquals("20260001", first.studentNumber());
        assertEquals(new BigDecimal("90.00"), first.score());
        assertEquals(new BigDecimal("4.00"), first.gradePoint());
        var exempt = parsed.rows().get(2);
        assertTrue(exempt.included());
        assertEquals(new BigDecimal("75.00"), exempt.score());
        assertEquals(new BigDecimal("2.50"), exempt.gradePoint());
        var invalid = parsed.rows().get(3);
        assertFalse(invalid.included());
        assertTrue(invalid.error().contains("成绩无效"));
        var duplicate = parsed.rows().get(4);
        assertFalse(duplicate.included());
        assertTrue(duplicate.error().contains("重复"));
    }

    @Test void generatedTemplateIsReadableAndHasExpectedHeaders() {
        var sheet = new XlsxSheetReader().read(new ByteArrayInputStream(GradeTemplateWriter.template()));
        assertEquals(List.of("学号", "姓名", "课程代码", "课程", "学分", "成绩", "备注"), sheet.get(0));
    }

    @Test void missingRequiredColumnIsRejected() {
        List<List<String>> rows = List.of(
                List.of("学号", "课程", "成绩"),
                List.of("20260001", "高等数学", "90")
        );
        var error = assertThrows(BizException.class,
                () -> parser.parse(new ByteArrayInputStream(GradeTemplateWriter.workbook(rows))));
        assertTrue(error.getMessage().contains("学分"));
    }
}
