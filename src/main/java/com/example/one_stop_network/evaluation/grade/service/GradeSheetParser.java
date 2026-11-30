package com.example.one_stop_network.evaluation.grade.service;

import com.example.one_stop_network.common.exception.BizException;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 成绩 Excel 表头识别与行校验。
 *
 * <p>必填列：学号、课程、学分、成绩；可选列：姓名、课程代码、备注。
 * 备注支持“免修 / 缓考 / 补考”政策口径（免修 75、缓考 60、补考按表内成绩）。</p>
 */
@Component
public class GradeSheetParser {
    private static final Map<String, BigDecimal> SCORE_WORD_VALUES = Map.of(
            "优秀", new BigDecimal("90"),
            "良好", new BigDecimal("80"),
            "中等", new BigDecimal("70"),
            "及格", new BigDecimal("60"),
            "合格", new BigDecimal("60"),
            "不及格", new BigDecimal("50"),
            "不合格", new BigDecimal("50"));

    public record ParsedRow(int rowNumber, String studentNumber, String studentName, String courseCode,
                            String courseName, BigDecimal credit, BigDecimal score, String rawScore,
                            String note, BigDecimal gradePoint, boolean included, String error) {}

    public record ParsedSheet(int totalRows, List<ParsedRow> rows) {}

    private final XlsxSheetReader reader = new XlsxSheetReader();

    public ParsedSheet parse(InputStream input) {
        List<List<String>> sheet = reader.read(input);
        if (sheet.isEmpty()) throw BizException.badRequest("成绩表为空，请下载模板后填写");
        int headerIndex = -1;
        for (int i = 0; i < Math.min(sheet.size(), 10); i++) {
            if (headerScore(sheet.get(i)) >= 2) {
                headerIndex = i;
                break;
            }
        }
        if (headerIndex < 0) throw BizException.badRequest("未识别到表头，请包含：学号、课程、学分、成绩");
        Map<String, Integer> columns = columns(sheet.get(headerIndex));
        requireColumn(columns, "studentNumber", "学号");
        requireColumn(columns, "courseName", "课程");
        requireColumn(columns, "credit", "学分");
        requireColumn(columns, "score", "成绩");

        List<ParsedRow> rows = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int total = 0;
        for (int i = headerIndex + 1; i < sheet.size(); i++) {
            List<String> values = sheet.get(i);
            if (isEmpty(values)) continue;
            total++;
            rows.add(parseRow(i + 1, values, columns, seen));
        }
        if (total == 0) throw BizException.badRequest("成绩表没有有效数据行");
        return new ParsedSheet(total, rows);
    }

    private ParsedRow parseRow(int rowNumber, List<String> values, Map<String, Integer> columns, Set<String> seen) {
        String studentNumber = text(values, columns.get("studentNumber"));
        String studentName = text(values, columns.get("studentName"));
        String courseCode = text(values, columns.get("courseCode"));
        String courseName = text(values, columns.get("courseName"));
        String rawCredit = text(values, columns.get("credit"));
        String rawScore = text(values, columns.get("score"));
        String note = text(values, columns.get("note"));

        List<String> errors = new ArrayList<>();
        if (studentNumber.isEmpty()) errors.add("学号为空");
        if (courseName.isEmpty()) errors.add("课程为空");
        BigDecimal credit = decimal(rawCredit);
        if (credit == null || credit.signum() <= 0 || credit.compareTo(new BigDecimal("100")) > 0)
            errors.add("学分无效(" + rawCredit + ")");

        BigDecimal score = applyPolicyScore(note);
        if (score == null) score = scoreOf(rawScore);
        if (score == null) errors.add("成绩无效(" + rawScore + ")");
        else if (score.compareTo(BigDecimal.ZERO) < 0 || score.compareTo(new BigDecimal("100")) > 0)
            errors.add("成绩应在0-100之间(" + rawScore + ")");

        if (!studentNumber.isEmpty() && !courseName.isEmpty()) {
            String key = studentNumber + "\u0000" + courseName;
            if (!seen.add(key)) errors.add("同一学生同一课程重复");
        }
        boolean included = errors.isEmpty();
        BigDecimal point = included ? GpaCalculator.gradePoint(score) : null;
        return new ParsedRow(rowNumber, studentNumber, studentName, courseCode, courseName,
                credit, score, rawScore, note, point, included, included ? null : String.join("；", errors));
    }

    private BigDecimal scoreOf(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) return null;
        BigDecimal word = SCORE_WORD_VALUES.get(text);
        if (word != null) return word;
        BigDecimal number = decimal(text);
        if (number != null) return number;
        for (Map.Entry<String, BigDecimal> entry : SCORE_WORD_VALUES.entrySet()) {
            if (text.contains(entry.getKey())) return entry.getValue();
        }
        return null;
    }

    private BigDecimal applyPolicyScore(String note) {
        if (note == null) return null;
        if (note.contains("免修")) return new BigDecimal("75.00");
        if (note.contains("缓考")) return new BigDecimal("60.00");
        return null;
    }

    private static Map<String, Integer> columns(List<String> header) {
        Map<String, Integer> columns = new LinkedHashMap<>();
        for (int i = 0; i < header.size(); i++) {
            String name = normalize(header.get(i));
            if (name.isEmpty()) continue;
            if (!columns.containsKey("studentNumber") && name.contains("学号")) columns.put("studentNumber", i);
            else if (!columns.containsKey("studentName") && (name.contains("姓名") || name.equals("名字"))) columns.put("studentName", i);
            else if (!columns.containsKey("courseCode") && (name.contains("课程代码") || name.contains("课程编号") || name.equals("课号"))) columns.put("courseCode", i);
            else if (!columns.containsKey("courseName") && (name.contains("课程") || name.contains("科目"))) columns.put("courseName", i);
            else if (!columns.containsKey("credit") && name.contains("学分")) columns.put("credit", i);
            else if (!columns.containsKey("score") && (name.contains("成绩") || name.contains("分数"))) columns.put("score", i);
            else if (!columns.containsKey("note") && name.contains("备注")) columns.put("note", i);
        }
        return columns;
    }

    private static int headerScore(List<String> header) {
        int score = 0;
        for (String value : header) {
            String name = normalize(value);
            if (name.contains("学号") || name.contains("课程") || name.contains("学分") || name.contains("成绩")) score++;
        }
        return score;
    }

    private static void requireColumn(Map<String, Integer> columns, String key, String label) {
        if (!columns.containsKey(key)) throw BizException.badRequest("成绩表缺少“" + label + "”列");
    }

    private static String text(List<String> values, Integer index) {
        if (index == null || index < 0 || index >= values.size()) return "";
        String value = values.get(index);
        if (value == null) return "";
        String trimmed = value.trim();
        return trimmed.length() > 500 ? trimmed.substring(0, 500) : trimmed;
    }

    private static BigDecimal decimal(String raw) {
        if (raw == null) return null;
        String cleaned = raw.trim().replaceAll("[^0-9.\\-]", "");
        if (cleaned.isEmpty() || cleaned.equals("-") || cleaned.equals(".")) return null;
        try {
            return new BigDecimal(cleaned).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static boolean isEmpty(List<String> values) {
        for (String value : values) if (value != null && !value.isBlank()) return false;
        return true;
    }

    private static String normalize(String value) {
        if (value == null) return "";
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("[\\s（）()：:、/]", "");
    }
}
