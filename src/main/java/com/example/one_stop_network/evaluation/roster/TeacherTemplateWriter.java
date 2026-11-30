package com.example.one_stop_network.evaluation.roster;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 生成教师名单导入 .xlsx 标准模板（仅使用 JDK ZIP，不依赖 POI）。
 * 第一个工作表“教师信息”只有固定表头，第二个工作表为填写说明；解析器只读第一个工作表。
 */
public final class TeacherTemplateWriter {
    private static final String XML_HEADER = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";
    private static final List<String> NOTES = List.of(
            "教师信息批量导入 · 标准模板填写说明",
            "1. 表头固定为：工号、姓名、性别、学院、职称（选填）、职务（选填）、联系电话（选填）、邮箱（选填）。",
            "2. 请勿增删列、修改列名或调整列顺序；表头缺失或顺序不符时，系统将在导入前校验并提示，不允许导入。",
            "3. 从第 2 行起逐行填写，空行会被忽略；同一文件内工号不可重复。",
            "4. 性别仅可填写“男”或“女”；工号为 3~20 位字母、数字或短横线。",
            "5. 导入即创建教师登录账号（账号=工号）与教师档案，账号角色为普通老师。",
            "6. 工号已存在时默认跳过；可选择“更新已有教师信息”，只更新档案字段，不改变账号角色与历史数据。",
            "7. 全量覆盖视为完整教师名单，未出现的教师移出在册（账号停用，档案保留），需二次确认。",
            "8. 保存格式请保持 .xlsx，不要改为 .xls、CSV 或加密文件。");

    private TeacherTemplateWriter() {}

    public static byte[] template() {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output)) {
            write(zip, "[Content_Types].xml", contentTypes());
            write(zip, "_rels/.rels", rootRels());
            write(zip, "xl/workbook.xml", workbook());
            write(zip, "xl/_rels/workbook.xml.rels", workbookRels());
            write(zip, "xl/styles.xml", styles());
            write(zip, "xl/worksheets/sheet1.xml", headerSheet());
            write(zip, "xl/worksheets/sheet2.xml", noteSheet());
            zip.finish();
            return output.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("生成教师导入模板失败", ex);
        }
    }

    private static void write(ZipOutputStream zip, String name, String text) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String contentTypes() {
        return XML_HEADER + """
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                <Default Extension="xml" ContentType="application/xml"/>
                <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                <Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
                </Types>""";
    }

    private static String rootRels() {
        return XML_HEADER + """
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                </Relationships>""";
    }

    private static String workbook() {
        return XML_HEADER + """
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                          xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                <sheets>
                <sheet name="教师信息" sheetId="1" r:id="rId1"/>
                <sheet name="填写说明" sheetId="2" r:id="rId2"/>
                </sheets>
                </workbook>""";
    }

    private static String workbookRels() {
        return XML_HEADER + """
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
                <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
                </Relationships>""";
    }

    private static String styles() {
        return XML_HEADER + """
                <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                <fonts count="2">
                <font><sz val="11"/><name val="Microsoft YaHei"/></font>
                <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Microsoft YaHei"/></font>
                </fonts>
                <fills count="3">
                <fill><patternFill patternType="none"/></fill>
                <fill><patternFill patternType="gray125"/></fill>
                <fill><patternFill patternType="solid"><fgColor rgb="FF1F4E79"/><bgColor indexed="64"/></patternFill></fill>
                </fills>
                <borders count="1"><border/></borders>
                <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
                <cellXfs count="2">
                <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
                <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
                </cellXfs>
                </styleSheet>""";
    }

    private static String headerSheet() {
        StringBuilder xml = new StringBuilder(XML_HEADER);
        xml.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        xml.append("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>");
        xml.append("<cols>");
        int[] widths = {16, 12, 8, 24, 14, 14, 18, 28};
        for (int i = 0; i < widths.length; i++) {
            xml.append("<col min=\"").append(i + 1).append("\" max=\"").append(i + 1)
                    .append("\" width=\"").append(widths[i]).append("\" customWidth=\"1\"/>");
        }
        xml.append("</cols><sheetData><row r=\"1\" ht=\"26\" customHeight=\"1\">");
        for (int i = 0; i < TeacherRosterParser.HEADERS.size(); i++) {
            xml.append("<c r=\"").append(columnName(i)).append("1\" s=\"1\" t=\"inlineStr\"><is><t>")
                    .append(escape(TeacherRosterParser.HEADERS.get(i))).append("</t></is></c>");
        }
        xml.append("</row></sheetData></worksheet>");
        return xml.toString();
    }

    private static String noteSheet() {
        StringBuilder xml = new StringBuilder(XML_HEADER);
        xml.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
                .append("<cols><col min=\"1\" max=\"1\" width=\"110\" customWidth=\"1\"/></cols><sheetData>");
        for (int i = 0; i < NOTES.size(); i++) {
            int row = i + 1;
            xml.append("<row r=\"").append(row).append("\"><c r=\"A").append(row)
                    .append("\" t=\"inlineStr\"><is><t>").append(escape(NOTES.get(i))).append("</t></is></c></row>");
        }
        xml.append("</sheetData></worksheet>");
        return xml.toString();
    }

    private static String columnName(int index) {
        StringBuilder name = new StringBuilder();
        int value = index + 1;
        while (value > 0) {
            int remainder = (value - 1) % 26;
            name.insert(0, (char) ('A' + remainder));
            value = (value - 1) / 26;
        }
        return name.toString();
    }

    private static String escape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
