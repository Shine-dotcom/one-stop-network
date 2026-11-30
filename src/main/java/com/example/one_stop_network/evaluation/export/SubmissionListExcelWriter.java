package com.example.one_stop_network.evaluation.export;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 申报清单 .xlsx 生成器：只使用 JDK ZIP + 手写 OOXML，不引入 POI。
 *
 * <p>导出人、导出时间与筛选条件同时写入工作表顶部说明行和文件属性，
 * 下载后的文件即使脱离系统也能追溯来源。</p>
 */
public final class SubmissionListExcelWriter {

    private static final String XML_HEADER = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";
    private static final DateTimeFormatter FILE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Shanghai"));
    private static final DateTimeFormatter ISO_TIME = DateTimeFormatter.ISO_INSTANT;

    private SubmissionListExcelWriter() {}

    public record Metadata(String creator, String title, String description, Instant createdAt) {}

    public static byte[] workbook(String sheetName, List<List<String>> rows, Metadata meta) {
        String safeSheet = sanitizeSheetName(sheetName);
        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output)) {
            write(zip, "[Content_Types].xml", contentTypes());
            write(zip, "_rels/.rels", rootRels());
            write(zip, "docProps/core.xml", coreProperties(meta));
            write(zip, "xl/workbook.xml", workbook(safeSheet));
            write(zip, "xl/_rels/workbook.xml.rels", workbookRels());
            write(zip, "xl/styles.xml", styles());
            write(zip, "xl/worksheets/sheet1.xml", sheet(rows, meta));
            zip.finish();
            return output.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("生成申报清单工作簿失败", ex);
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
                <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
                <Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>
                </Types>""";
    }

    private static String rootRels() {
        return XML_HEADER + """
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>
                </Relationships>""";
    }

    private static String coreProperties(Metadata meta) {
        String creator = meta == null || meta.creator() == null ? "" : meta.creator();
        String title = meta == null || meta.title() == null ? "综合素质测评申报清单" : meta.title();
        String description = meta == null || meta.description() == null ? "" : meta.description();
        Instant created = meta == null || meta.createdAt() == null ? Instant.now() : meta.createdAt();
        return XML_HEADER + """
                <cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties"
                  xmlns:dc="http://purl.org/dc/elements/1.1/"
                  xmlns:dcterms="http://purl.org/dc/terms/"
                  xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
                <dc:creator>%s</dc:creator>
                <cp:lastModifiedBy>%s</cp:lastModifiedBy>
                <dc:title>%s</dc:title>
                <dc:description>%s</dc:description>
                <dcterms:created xsi:type="dcterms:W3CDTF">%s</dcterms:created>
                <dcterms:modified xsi:type="dcterms:W3CDTF">%s</dcterms:modified>
                </cp:coreProperties>""".formatted(escape(creator), escape(creator), escape(title),
                escape(description), ISO_TIME.format(created), ISO_TIME.format(created));
    }

    private static String workbook(String sheetName) {
        return XML_HEADER + """
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                          xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                <sheets><sheet name="%s" sheetId="1" r:id="rId1"/></sheets>
                </workbook>""".formatted(escape(sheetName));
    }

    private static String workbookRels() {
        return XML_HEADER + """
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
                </Relationships>""";
    }

    private static String styles() {
        return XML_HEADER + """
                <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                <fonts count="3">
                  <font><sz val="11"/><name val="Calibri"/></font>
                  <font><b/><sz val="14"/><name val="微软雅黑"/></font>
                  <font><b/><sz val="11"/><name val="微软雅黑"/></font>
                </fonts>
                <fills count="3">
                  <fill><patternFill patternType="none"/></fill>
                  <fill><patternFill patternType="gray125"/></fill>
                  <fill><patternFill patternType="solid"><fgColor rgb="FFE8EEF7"/><bgColor indexed="64"/></patternFill></fill>
                </fills>
                <borders count="1"><border/></borders>
                <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
                <cellXfs count="4">
                  <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
                  <xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>
                  <xf numFmtId="0" fontId="2" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
                  <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1">
                    <alignment vertical="top" wrapText="1"/>
                  </xf>
                </cellXfs>
                </styleSheet>""";
    }

    private static String sheet(List<List<String>> rows, Metadata meta) {
        int width = rows.stream().mapToInt(List::size).max().orElse(0);
        StringBuilder xml = new StringBuilder(XML_HEADER);
        xml.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        xml.append("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"5\" topLeftCell=\"A6\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>");
        xml.append("<cols>");
        for (int i = 0; i < width; i++) {
            int colWidth = i == 0 ? 10 : (i == 6 ? 42 : 20);
            xml.append("<col min=\"").append(i + 1).append("\" max=\"").append(i + 1)
                    .append("\" width=\"").append(colWidth).append("\" customWidth=\"1\"/>");
        }
        xml.append("</cols><sheetData>");
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            List<String> row = rows.get(rowIndex);
            int style = rowIndex == 0 ? 1 : (rowIndex == 4 ? 2 : 3);
            xml.append("<row r=\"").append(rowIndex + 1).append("\">");
            for (int columnIndex = 0; columnIndex < row.size(); columnIndex++) {
                String reference = columnName(columnIndex) + (rowIndex + 1);
                xml.append("<c r=\"").append(reference).append("\" s=\"").append(style)
                        .append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                        .append(escape(row.get(columnIndex))).append("</t></is></c>");
            }
            xml.append("</row>");
        }
        xml.append("</sheetData>");
        if (meta != null) {
            // 工作表页脚再写一次导出信息，打印或另存时仍保留来源。
            xml.append("<headerFooter><oddFooter>&amp;L").append(escape(meta.creator()))
                    .append("&amp;R").append(escape(FILE_TIME.format(meta.createdAt())))
                    .append("</oddFooter></headerFooter>");
        }
        xml.append("</worksheet>");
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

    private static String sanitizeSheetName(String value) {
        if (value == null || value.isBlank()) return "申报清单";
        String clean = value.replaceAll("[\\\\/?*\\[\\]:]", " ").trim();
        return clean.isEmpty() ? "申报清单" : clean.substring(0, Math.min(31, clean.length()));
    }

    private static String escape(String value) {
        if (value == null) return "";
        // 去掉 XML 1.0 不允许的控制字符，避免下载文件损坏。
        String clean = value.replaceAll("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]", "");
        return clean.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
