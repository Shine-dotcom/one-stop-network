package com.example.one_stop_network.evaluation.grade.service;

import com.example.one_stop_network.common.exception.BizException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 轻量 XLSX 读取器（JDK ZIP + JAXP，不引入额外依赖）。
 *
 * <p>只读取第一个工作表，支持共享字符串、内联字符串、数字和公式缓存值；
 * 对行数、列数、解压总大小设上限，并禁用 DOCTYPE/外部实体，避免 XXE 与压缩炸弹。
 * 旧版二进制 .xls 不支持，需另存为 .xlsx。</p>
 */
public class XlsxSheetReader {
    private static final int MAX_ROWS = 5000;
    private static final int MAX_COLUMNS = 30;
    private static final long MAX_UNCOMPRESSED_BYTES = 50L * 1024 * 1024;

    public List<List<String>> read(InputStream input) {
        return readRows(input).stream().map(SheetRow::values).toList();
    }

    /** 带 Excel 原始行号的一行数据，供需要提示“第 N 行错误”的导入场景使用。 */
    public record SheetRow(int rowNumber, List<String> values) {}

    /**
     * 与 {@link #read(InputStream)} 相同，但保留每行在 Excel 中的真实行号。
     * 空行不会出现在 XML 中，因此行号不能简单用下标推导。
     */
    public List<SheetRow> readRows(InputStream input) {
        Map<String, byte[]> entries = unzip(input);
        String sheetPath = entries.keySet().stream()
                .filter(name -> name.matches("xl/worksheets/sheet\\d+\\.xml"))
                .min(Comparator.comparingInt(XlsxSheetReader::sheetNumber))
                .orElse(null);
        if (sheetPath == null) throw BizException.badRequest("Excel 中未找到工作表，请使用 .xlsx 模板");
        List<String> shared = entries.containsKey("xl/sharedStrings.xml")
                ? parseSharedStrings(entries.get("xl/sharedStrings.xml")) : List.of();
        return parseSheet(entries.get(sheetPath), shared);
    }

    private Map<String, byte[]> unzip(InputStream input) {
        Map<String, byte[]> entries = new HashMap<>();
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                if (entries.size() >= 200) throw BizException.badRequest("Excel 压缩包条目过多");
                byte[] bytes = zip.readNBytes((int) MAX_UNCOMPRESSED_BYTES + 1);
                if (bytes.length > MAX_UNCOMPRESSED_BYTES) throw BizException.badRequest("Excel 单个条目超过 50MB 限制");
                total += bytes.length;
                if (total > MAX_UNCOMPRESSED_BYTES) throw BizException.badRequest("Excel 解压后超过 50MB 限制");
                entries.put(entry.getName(), bytes);
            }
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw BizException.badRequest("无法读取 Excel 文件，请确认是 .xlsx 格式且未加密");
        }
        return entries;
    }

    private List<String> parseSharedStrings(byte[] xml) {
        Document document = parse(xml);
        List<String> values = new ArrayList<>();
        NodeList items = document.getElementsByTagName("si");
        for (int i = 0; i < items.getLength(); i++) {
            values.add(text((Element) items.item(i)));
        }
        return values;
    }

    private List<SheetRow> parseSheet(byte[] xml, List<String> shared) {
        Document document = parse(xml);
        NodeList rows = document.getElementsByTagName("row");
        if (rows.getLength() > MAX_ROWS) throw BizException.badRequest("成绩表最多支持 " + MAX_ROWS + " 行");
        List<SheetRow> result = new ArrayList<>();
        for (int i = 0; i < rows.getLength(); i++) {
            Element row = (Element) rows.item(i);
            if (i >= MAX_ROWS) break;
            List<String> values = new ArrayList<>();
            NodeList cells = row.getElementsByTagName("c");
            for (int j = 0; j < cells.getLength(); j++) {
                Element cell = (Element) cells.item(j);
                int column = columnIndex(cell.getAttribute("r"));
                if (column < 0 || column >= MAX_COLUMNS) continue;
                while (values.size() <= column) values.add("");
                values.set(column, cellValue(cell, shared));
            }
            result.add(new SheetRow(rowNumber(row, result.size() + 1), values));
        }
        return result;
    }

    /** 优先使用 row 的 r 属性（真实行号），缺失时退回顺序号。 */
    private static int rowNumber(Element row, int fallback) {
        String attribute = row.getAttribute("r");
        if (attribute == null || attribute.isBlank()) return fallback;
        try {
            int value = Integer.parseInt(attribute.trim());
            return value > 0 ? value : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private String cellValue(Element cell, List<String> shared) {
        String type = cell.getAttribute("t");
        if ("inlineStr".equals(type)) return text(cell);
        String raw = firstTagText(cell, "v");
        if (raw == null) raw = "";
        if ("s".equals(type)) {
            try {
                int index = Integer.parseInt(raw.trim());
                return index >= 0 && index < shared.size() ? shared.get(index) : "";
            } catch (NumberFormatException ex) {
                return "";
            }
        }
        if ("b".equals(type)) return "1".equals(raw.trim()) ? "TRUE" : "FALSE";
        return raw;
    }

    private static String text(Element element) {
        NodeList texts = element.getElementsByTagName("t");
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < texts.getLength(); i++) builder.append(texts.item(i).getTextContent());
        return builder.toString();
    }

    private static String firstTagText(Element element, String tag) {
        NodeList nodes = element.getElementsByTagName(tag);
        if (nodes.getLength() == 0) return null;
        Node node = nodes.item(0);
        return node.getTextContent();
    }

    private static int columnIndex(String reference) {
        if (reference == null || reference.isBlank()) return -1;
        int index = 0;
        int letters = 0;
        for (int i = 0; i < reference.length(); i++) {
            char ch = reference.charAt(i);
            if (ch >= 'A' && ch <= 'Z') {
                index = index * 26 + (ch - 'A' + 1);
                letters++;
            } else if (ch >= 'a' && ch <= 'z') {
                index = index * 26 + (ch - 'a' + 1);
                letters++;
            } else break;
        }
        return letters == 0 ? -1 : index - 1;
    }

    private static int sheetNumber(String path) {
        try {
            String digits = path.replaceAll("\\D+", "");
            return digits.isEmpty() ? Integer.MAX_VALUE : Integer.parseInt(digits);
        } catch (NumberFormatException ex) {
            return Integer.MAX_VALUE;
        }
    }

    private static Document parse(byte[] xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        } catch (Exception ex) {
            throw BizException.badRequest("Excel 内部 XML 解析失败：" + ex.getMessage());
        }
    }

    /** 供模板生成等场景复用的 UTF-8 字节工具。 */
    public static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
