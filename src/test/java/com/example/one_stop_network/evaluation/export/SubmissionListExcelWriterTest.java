package com.example.one_stop_network.evaluation.export;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

class SubmissionListExcelWriterTest {

    @Test
    void workbookContainsWatermarkRowsAndDocumentMetadata() throws Exception {
        var created = Instant.parse("2026-11-30T04:25:00Z");
        byte[] bytes = SubmissionListExcelWriter.workbook("申报清单", List.of(
                List.of("标题"),
                List.of("导出人：张老师（辅导员）"),
                List.of("筛选条件：学年=2026-2027"),
                List.of("文件标识：EXP-1"),
                List.of("学生姓名", "学号"),
                List.of("张三", "20260001")
        ), new SubmissionListExcelWriter.Metadata("张老师", "综合素质测评申报清单",
                "导出人：张老师；文件标识：EXP-1", created));

        Map<String, String> entries = unzip(bytes);
        assertTrue(entries.containsKey("[Content_Types].xml"));
        assertTrue(entries.containsKey("docProps/core.xml"));
        assertTrue(entries.get("docProps/core.xml").contains("张老师"));
        String sheet = entries.get("xl/worksheets/sheet1.xml");
        assertTrue(sheet.contains("导出人：张老师"));
        assertTrue(sheet.contains("筛选条件：学年=2026-2027"));
        assertTrue(sheet.contains("EXP-1"));
        assertTrue(sheet.contains("张三"));
        assertTrue(sheet.contains("20260001"));
        // 页脚再次写入导出人与导出时间，打印时仍可追溯。
        assertTrue(sheet.contains("<headerFooter>"));
    }

    private static Map<String, String> unzip(byte[] bytes) throws Exception {
        Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return entries;
    }
}
