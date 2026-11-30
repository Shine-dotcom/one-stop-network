package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.grade.service.GradeTemplateWriter;
import com.example.one_stop_network.evaluation.grade.service.XlsxSheetReader;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TeacherRosterParserTest {

    private final TeacherRosterParser parser = new TeacherRosterParser();

    private TeacherRosterParser.ParsedSheet parse(List<List<String>> rows) {
        return parser.parse(new ByteArrayInputStream(GradeTemplateWriter.workbook(rows)));
    }

    @Test void acceptsStandardTemplateWithOptionalColumns() {
        var sheet = parse(List.of(
                TeacherRosterParser.HEADERS,
                List.of("T2026001", "王老师", "男", "数字技术应用产业学院", "讲师", "辅导员", "13800001111", "w@x.edu.cn"),
                List.of("T2026002", "李老师", "女", "数字技术应用产业学院", "", "", "", "")));
        assertEquals(2, sheet.totalRows());
        assertNull(sheet.rows().get(0).error());
        assertNull(sheet.rows().get(1).error(), "职称/职务/电话/邮箱均选填");
        assertEquals("T2026002", sheet.rows().get(1).employeeNo());
        assertNull(sheet.rows().get(1).email());
    }

    @Test void rejectsWrongHeaderAndReportsRowErrors() {
        var header = assertThrows(BizException.class, () -> parse(List.of(
                List.of("工号", "姓名", "性别", "学院", "职称", "职务", "联系电话"),
                List.of("T1", "王", "男", "学院", "", "", ""))));
        assertTrue(header.getMessage().contains("缺少列"), header.getMessage());
        assertTrue(header.getMessage().contains("邮箱"), header.getMessage());

        var sheet = parse(List.of(
                TeacherRosterParser.HEADERS,
                List.of("", "王老师", "未知", "", "x", "y", "123", "bad"),
                List.of("T2026001", "王老师", "男", "数字技术应用产业学院", "", "", "13800001111", ""),
                List.of("T2026001", "王老", "女", "数字技术应用产业学院", "", "", "", "")));
        String error = sheet.rows().get(0).error();
        assertTrue(error.contains("工号不能为空"), error);
        assertTrue(error.contains("性别只能填写"), error);
        assertTrue(error.contains("学院不能为空"), error);
        assertTrue(error.contains("联系电话格式不正确"), error);
        assertTrue(error.contains("邮箱格式不正确"), error);
        assertEquals(3, sheet.rows().size());
        assertEquals("T2026001", sheet.rows().get(2).employeeNo());
        assertNotNull(sheet.rows().get(2).error(), "同行文件内工号重复应标记错误");
        assertTrue(sheet.rows().get(2).error().contains("工号在文件内重复"),
                sheet.rows().get(2).error());
    }

    @Test void generatedTemplateHasExactHeaders() {
        var read = new XlsxSheetReader().read(new ByteArrayInputStream(TeacherTemplateWriter.template()));
        assertEquals(TeacherRosterParser.HEADERS, read.get(0));
        var ex = assertThrows(BizException.class, () -> parser.parse(new ByteArrayInputStream(TeacherTemplateWriter.template())));
        assertTrue(ex.getMessage().contains("没有有效数据行"), ex.getMessage());
    }
}
