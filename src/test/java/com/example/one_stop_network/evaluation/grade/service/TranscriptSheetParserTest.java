package com.example.one_stop_network.evaluation.grade.service;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TranscriptSheetParserTest {
    private final TranscriptSheetParser parser = new TranscriptSheetParser();

    /** 模拟教务系统导出的班级成绩单：课程横向排列，含汇总列、五级制成绩与缺考行。 */
    private static List<List<String>> transcriptRows() {
        return List.of(
                List.of("年级：", "2024", "院(系)/部：", "数字技术应用产业学院", "", "", "", "专业：", "数据科学与大数据技术",
                        "", "", "行政班级：", "24产（6）", "", "", "", "学生人数：3"),
                List.of("课程/环节   成绩   [类别][学分]   学生", "", "", "[0112971]高等数学（一）", "[0511001]大学英语（一）",
                        "[1321001]“四史”大讲堂（一）", "总成绩", "平均成绩", "学分绩点", "平均学分绩点"),
                List.of("", "", "", "[必修5.0]", "[必修3.0]", "[限选1.0]", "", "", "", ""),
                List.of("1", "2024160631", "张三", "     93.00", "95.00", "优秀", "817", "90.78", "93.8", "4.07826"),
                List.of("2", "2024160602", "李四", "86.00", "", "良好", "797", "88.56", "87.9", "3.821739"),
                List.of("3", "2024160603", "王五", "缺考", "88.00", "及格", "781", "86.78", "87.2", "3.791304")
        );
    }

    @Test void parsesWideTranscriptWithLetterGradesAndSummaryColumns() {
        var parsed = parser.parse(transcriptRows());

        assertEquals(8, parsed.totalRows());
        assertEquals(8, parsed.rows().size());
        assertEquals(1, parsed.rows().stream().filter(row -> !row.included()).count());

        var zhangMath = parsed.rows().get(0);
        assertEquals("2024160631", zhangMath.studentNumber());
        assertEquals("张三", zhangMath.studentName());
        assertEquals("0112971", zhangMath.courseCode());
        assertEquals("高等数学（一）", zhangMath.courseName());
        assertEquals(new BigDecimal("5.00"), zhangMath.credit());
        assertEquals(new BigDecimal("93.00"), zhangMath.score());
        assertEquals(new BigDecimal("4.30"), zhangMath.gradePoint());
        assertEquals(4, zhangMath.rowNumber());

        var zhangIdea = parsed.rows().get(2);
        assertEquals("优秀", zhangIdea.rawScore());
        assertEquals(new BigDecimal("95.00"), zhangIdea.score());
        assertEquals(new BigDecimal("4.50"), zhangIdea.gradePoint());

        var liEnglishMissing = parsed.rows().get(4);
        assertEquals("“四史”大讲堂（一）", liEnglishMissing.courseName());
        assertEquals("良好", liEnglishMissing.rawScore());

        var wangMath = parsed.rows().get(5);
        assertFalse(wangMath.included());
        assertTrue(wangMath.error().contains("成绩无效"));
    }

    @Test void computesWeightedAverageGpaAndAcademicScoreFromTranscript() {
        var parsed = parser.parse(transcriptRows());
        BigDecimal credits = BigDecimal.ZERO;
        BigDecimal scoreSum = BigDecimal.ZERO;
        BigDecimal pointSum = BigDecimal.ZERO;
        for (var row : parsed.rows()) {
            if (!row.included() || !"2024160631".equals(row.studentNumber())) continue;
            credits = credits.add(row.credit());
            scoreSum = scoreSum.add(row.score().multiply(row.credit()));
            pointSum = pointSum.add(row.gradePoint().multiply(row.credit()));
        }
        // 张三：高数 93×5 + 英语 95×3 + 四史 优秀95×1 = 845，共 9 学分。
        assertEquals(new BigDecimal("9.00"), credits);
        assertEquals(new BigDecimal("93.8889"), GpaCalculator.weightedAverage(scoreSum, credits));
        assertEquals(new BigDecimal("4.3889"), GpaCalculator.weightedGpa(pointSum, credits));
        assertEquals(new BigDecimal("42.2500"),
                GpaCalculator.academicScore(GpaCalculator.weightedAverage(scoreSum, credits)));

        // 五级制换算出的绩点与百分制公式完全一致：优秀 95→4.5、良好 85→3.5、及格 65→1.5。
        assertEquals(new BigDecimal("4.50"), GpaCalculator.gradePoint(new BigDecimal("95")));
        assertEquals(new BigDecimal("3.50"), GpaCalculator.gradePoint(new BigDecimal("85")));
        assertEquals(new BigDecimal("1.50"), GpaCalculator.gradePoint(new BigDecimal("65")));
        assertEquals(new BigDecimal("0.00"), GpaCalculator.gradePoint(new BigDecimal("50")));
    }

    @Test void autoDetectsWideTranscriptAndKeepsLongTemplateWorking() {
        var wide = new GradeWorkbookParser().parse(new ByteArrayInputStream(
                GradeTemplateWriter.workbook(transcriptRows())));
        assertEquals(8, wide.totalRows());        List<List<String>> longRows = List.of(
                List.of("学号", "姓名", "课程", "学分", "成绩"),
                List.of("2024160631", "张三", "高等数学（一）", "5.0", "93")
        );
        var parsedLong = new GradeWorkbookParser().parse(new ByteArrayInputStream(
                GradeTemplateWriter.workbook(longRows)));
        assertEquals(1, parsedLong.totalRows());
        assertEquals("高等数学（一）", parsedLong.rows().get(0).courseName());
    }
}
