package com.example.one_stop_network.evaluation.grade.service;

import com.example.one_stop_network.common.exception.BizException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 教务系统“班级成绩单”解析器（课程横向排列的宽表）。
 *
 * <p>典型结构（上饶师范学院教务系统导出）：</p>
 * <pre>
 * 第1行：年级 / 院系 / 专业 / 行政班级 / 学生人数
 * 第2行：序号  学号  姓名  [0112971]高等数学（一）  [0112973]线性代数 ... 总成绩 平均成绩 学分绩点 平均学分绩点
 * 第3行：                  [必修5.0]              [必修4.0]            ...
 * 第4行起：学生成绩，成绩可为百分制数字或 优秀/良好/中等/及格/不及格
 * </pre>
 *
 * <p>解析时自动识别课程列、学分、学号列与姓名列，跳过“总成绩/平均成绩/绩点”等汇总列；
 * 空成绩表示该生未修读该课程，不计入分母。课程成绩与学分最终折算为
 * 加权平均分、平均学分绩点与综测智育“考试课程分”。</p>
 */
public class TranscriptSheetParser {
    /** 形如 [0112971]高等数学（一）。 */
    private static final Pattern SUBJECT_HEADER = Pattern.compile("^\\[([^\\]]+)]\\s*(.+)$");
    private static final Pattern DECIMAL = Pattern.compile("\\d+(?:\\.\\d+)?");
    private static final Pattern STUDENT_NUMBER = Pattern.compile("\\d{6,20}");
    private static final Pattern CJK = Pattern.compile("[\\u4e00-\\u9fa5]");
    private static final BigDecimal MAX_CREDIT = new BigDecimal("100");
    private static final int MAX_HEADER_SCAN = 10;

    private record Subject(String code, String name, BigDecimal credit) {}

    private record Header(int index, Map<Integer, Subject> subjects) {}

    private record Columns(int number, int name) {}

    /** 是否为教务系统横向成绩单（表头行与下一行学分同时匹配）。 */
    public boolean looksLikeTranscript(List<List<String>> sheet) {
        return detectHeader(sheet) != null;
    }

    public GradeSheetParser.ParsedSheet parse(List<List<String>> sheet) {
        Header header = detectHeader(sheet);
        if (header == null) {
            throw BizException.badRequest("未识别到教务系统成绩单：需要课程名表头行及其下方的 [类别][学分] 行");
        }
        Columns columns = locateColumns(sheet, header);
        int dataStart = header.index() + 2;
        List<GradeSheetParser.ParsedRow> rows = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int total = 0;
        int studentRows = 0;
        for (int r = dataStart; r < sheet.size(); r++) {
            List<String> values = sheet.get(r);
            String studentNumber = cell(values, columns.number());
            if (studentNumber.isEmpty()) continue;
            studentRows++;
            String studentName = cell(values, columns.name());
            for (Map.Entry<Integer, Subject> entry : header.subjects().entrySet()) {
                String rawScore = cell(values, entry.getKey());
                if (rawScore.isEmpty()) continue;
                total++;
                rows.add(parseRow(r + 1, studentNumber, studentName, entry.getValue(), rawScore, seen));
            }
        }
        if (studentRows == 0) throw BizException.badRequest("成绩单中没有识别到学生成绩行，请确认学号与姓名列");
        if (total == 0) throw BizException.badRequest("成绩单中没有识别到任何课程成绩");
        return new GradeSheetParser.ParsedSheet(total, rows);
    }

    private GradeSheetParser.ParsedRow parseRow(int rowNumber, String studentNumber, String studentName,
                                                Subject subject, String rawScore, Set<String> seen) {
        List<String> errors = new ArrayList<>();
        BigDecimal score = GpaCalculator.wordScore(rawScore);
        if (score == null) score = decimal(rawScore);
        if (score == null) {
            errors.add("成绩无效(" + rawScore + ")");
        } else if (score.compareTo(BigDecimal.ZERO) < 0 || score.compareTo(new BigDecimal("100")) > 0) {
            errors.add("成绩应在0-100之间(" + rawScore + ")");
        }
        String key = studentNumber + "\u0000" + subject.name();
        if (!seen.add(key)) errors.add("同一学生同一课程重复");
        boolean included = errors.isEmpty();
        BigDecimal point = included ? GpaCalculator.gradePoint(score) : null;
        return new GradeSheetParser.ParsedRow(rowNumber, studentNumber, studentName, subject.code(),
                subject.name(), subject.credit(), score, rawScore, "", point, included,
                included ? null : String.join("；", errors));
    }

    private Header detectHeader(List<List<String>> sheet) {
        int limit = Math.min(sheet.size() - 1, MAX_HEADER_SCAN);
        for (int i = 0; i < limit; i++) {
            List<String> headerRow = sheet.get(i);
            List<String> creditRow = sheet.get(i + 1);
            Map<Integer, Subject> subjects = new LinkedHashMap<>();
            for (int c = 0; c < headerRow.size(); c++) {
                String raw = cell(headerRow, c);
                if (raw.isEmpty()) continue;
                Matcher matcher = SUBJECT_HEADER.matcher(raw);
                if (!matcher.matches()) continue;
                BigDecimal credit = creditOf(creditRow, c);
                if (credit == null) continue;
                String name = matcher.group(2).trim();
                if (name.isEmpty()) continue;
                subjects.put(c, new Subject(matcher.group(1).trim(), name, credit));
            }
            if (!subjects.isEmpty()) return new Header(i, subjects);
        }
        return null;
    }

    private Columns locateColumns(List<List<String>> sheet, Header header) {
        int firstSubject = header.subjects().keySet().stream().min(Integer::compareTo).orElse(0);
        int number = explicitColumn(sheet.get(header.index()), "学号", firstSubject);
        int name = explicitColumn(sheet.get(header.index()), "姓名", firstSubject);
        if (number >= 0 && name >= 0) return new Columns(number, name);

        int dataStart = header.index() + 2;
        int numberBest = -1, numberHits = 0;
        int nameBest = -1, nameHits = 0;
        for (int c = 0; c < firstSubject; c++) {
            int numbers = 0, names = 0;
            for (int r = dataStart; r < sheet.size(); r++) {
                String value = cell(sheet.get(r), c);
                if (STUDENT_NUMBER.matcher(value).matches()) numbers++;
                if (isPersonName(value)) names++;
            }
            if (numbers > numberHits) {
                numberHits = numbers;
                numberBest = c;
            }
            if (names > nameHits) {
                nameHits = names;
                nameBest = c;
            }
        }
        if (number < 0 && numberHits > 0) number = numberBest;
        if (name < 0 && nameHits > 0) name = nameBest;
        if (number < 0 || name < 0) {
            throw BizException.badRequest("未识别到成绩单的学号/姓名列，请在表头保留“学号”“姓名”");
        }
        return new Columns(number, name);
    }

    private static int explicitColumn(List<String> header, String label, int limit) {
        for (int c = 0; c < Math.min(limit, header.size()); c++) {
            if (cell(header, c).contains(label)) return c;
        }
        return -1;
    }

    private static boolean isPersonName(String value) {
        return value.length() >= 2 && value.length() <= 20
                && !value.matches(".*\\d.*") && CJK.matcher(value).find();
    }

    private static BigDecimal creditOf(List<String> row, int column) {
        String raw = cell(row, column);
        if (raw.isEmpty()) return null;
        Matcher matcher = DECIMAL.matcher(raw.replace(',', '.'));
        if (!matcher.find()) return null;
        try {
            BigDecimal credit = new BigDecimal(matcher.group()).setScale(2, RoundingMode.HALF_UP);
            if (credit.signum() <= 0 || credit.compareTo(MAX_CREDIT) > 0) return null;
            return credit;
        } catch (NumberFormatException ex) {
            return null;
        }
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

    private static String cell(List<String> values, int index) {
        if (values == null || index < 0 || index >= values.size()) return "";
        String value = values.get(index);
        if (value == null) return "";
        String trimmed = value.trim();
        return trimmed.length() > 500 ? trimmed.substring(0, 500) : trimmed;
    }
}
