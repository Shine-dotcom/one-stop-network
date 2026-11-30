package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.grade.service.GradeTemplateWriter;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StudentRosterParserTest {

    private final StudentRosterParser parser = new StudentRosterParser();

    private StudentRosterParser.ParsedSheet parse(List<List<String>> rows) {
        return parser.parse(new ByteArrayInputStream(GradeTemplateWriter.workbook(rows)));
    }

    @Test void acceptsStandardTemplateAndValidatesEachRow() {
        var sheet = parse(List.of(
                StudentRosterParser.HEADERS,
                List.of("2026000001", "张三", "男", "数字技术应用产业学院", "计算机科学与技术", "计科2026级1班", "2026", "13800001111"),
                List.of("2026000002", "李四", "女", "数字技术应用产业学院", "软件工程", "软工2026级1班", "2026", ""),
                List.of("2026000003", "", "未知", "数字技术应用产业学院", "软件工程", "软工2026级1班", "26级", "123")));

        assertEquals(3, sheet.totalRows());
        assertNull(sheet.rows().get(0).error());
        assertNull(sheet.rows().get(1).error(), "联系电话选填，留空应通过校验");
        assertEquals(2026, sheet.rows().get(1).enrollmentYear());

        String error = sheet.rows().get(2).error();
        assertNotNull(error);
        assertTrue(error.contains("姓名不能为空"), error);
        assertTrue(error.contains("性别只能填写"), error);
        assertTrue(error.contains("入学年份应为 4 位数字"), error);
        assertTrue(error.contains("联系电话格式不正确"), error);
    }

    @Test void rejectsMissingColumnWithExplicitMessage() {
        var ex = assertThrows(BizException.class, () -> parse(List.of(
                List.of("学号", "姓名", "性别", "学院", "专业", "班级", "入学年份"),
                List.of("2026000001", "张三", "男", "数字技术应用产业学院", "计算机科学与技术", "计科2026级1班", "2026"))));
        assertTrue(ex.getMessage().contains("缺少列"), ex.getMessage());
        assertTrue(ex.getMessage().contains("联系电话"), ex.getMessage());
    }

    @Test void rejectsRenamedOrReorderedHeader() {
        var ex = assertThrows(BizException.class, () -> parse(List.of(
                List.of("学号", "姓名", "性别", "学院", "专业", "班级", "入学年份", "手机号"),
                List.of("2026000001", "张三", "男", "数字技术应用产业学院", "计算机科学与技术", "计科2026级1班", "2026", "13800001111"))));
        assertTrue(ex.getMessage().contains("第 8 列应为“联系电话”"), ex.getMessage());
        assertTrue(ex.getMessage().contains("不要增删列"), ex.getMessage());

        var reordered = assertThrows(BizException.class, () -> parse(List.of(
                List.of("姓名", "学号", "性别", "学院", "专业", "班级", "入学年份", "联系电话"))));
        assertTrue(reordered.getMessage().contains("第 1 列应为“学号”"), reordered.getMessage());
    }

    @Test void rejectsExtraColumn() {
        var ex = assertThrows(BizException.class, () -> parse(List.of(
                List.of("学号", "姓名", "性别", "学院", "专业", "班级", "入学年份", "联系电话", "备注"),
                List.of("2026000001", "张三", "男", "数字技术应用产业学院", "计算机科学与技术", "计科2026级1班", "2026", "13800001111", "x"))));
        assertTrue(ex.getMessage().contains("多出 1 列"), ex.getMessage());
    }

    @Test void marksDuplicateStudentNumberWithinFile() {
        var sheet = parse(List.of(
                StudentRosterParser.HEADERS,
                List.of("2026000001", "张三", "男", "数字技术应用产业学院", "计算机科学与技术", "计科2026级1班", "2026", ""),
                List.of("2026000001", "张三", "女", "数字技术应用产业学院", "计算机科学与技术", "计科2026级1班", "2026", "")));
        assertNull(sheet.rows().get(0).error());
        assertTrue(sheet.rows().get(1).error().contains("学号在文件内重复（首次出现在第 2 行）"),
                sheet.rows().get(1).error());
    }

    @Test void ignoresBlankRowsAndRejectsEmptyData() {
        var sheet = parse(List.of(
                StudentRosterParser.HEADERS,
                List.of(),
                List.of("2026000001", "张三", "男", "数字技术应用产业学院", "计算机科学与技术", "计科2026级1班", "2026", ""),
                List.of("", "", "", "", "", "", "", "")));
        assertEquals(1, sheet.totalRows());

        var ex = assertThrows(BizException.class, () -> parse(List.of(StudentRosterParser.HEADERS)));
        assertTrue(ex.getMessage().contains("没有有效数据行"), ex.getMessage());
    }

    @Test void generatedTemplateHasExactHeadersAndNoSampleData() throws Exception {
        byte[] template = StudentTemplateWriter.template();
        var read = new com.example.one_stop_network.evaluation.grade.service.XlsxSheetReader()
                .read(new ByteArrayInputStream(template));
        assertEquals(StudentRosterParser.HEADERS, read.get(0), "模板第一个工作表首行必须是固定表头");
        // 模板只有表头，没有数据行：应提示先填写，而不是把示例或说明当作学生数据导入。
        var ex = assertThrows(BizException.class,
                () -> parser.parse(new ByteArrayInputStream(template)));
        assertTrue(ex.getMessage().contains("没有有效数据行"), ex.getMessage());
    }
}
