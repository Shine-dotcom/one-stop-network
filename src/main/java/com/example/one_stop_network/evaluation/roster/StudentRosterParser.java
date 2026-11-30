package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.grade.service.XlsxSheetReader;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 学生名单导入模板解析器。
 *
 * <p>表头固定为：学号、姓名、性别、学院、专业、班级、入学年份、联系电话（选填）。
 * 表头缺失、列名被改或顺序被调整时，在上传阶段直接拒绝并指出具体差异，
 * 不使用“按列名猜列”的宽松匹配，从源头保证模板一致性。</p>
 *
 * <p>解析器只做与数据库无关的语法校验（必填、格式、文件内重复），
 * 学院/专业/班级是否存在于字典由 {@link StudentRosterService} 继续校验。</p>
 */
public class StudentRosterParser {

    public static final List<String> HEADERS =
            List.of("学号", "姓名", "性别", "学院", "专业", "班级", "入学年份", "联系电话");

    private static final Pattern STUDENT_NUMBER = Pattern.compile("[0-9A-Za-z]{4,20}");
    private static final Pattern PHONE = Pattern.compile("1[3-9]\\d{9}");
    private static final int MAX_ROWS = 2000;

    /** 一行解析结果；error 为 null 表示语法校验通过（仍需字典校验）。 */
    public record ParsedRow(int rowNumber, String studentNumber, String studentName, String gender,
                            String college, String major, String className, Integer enrollmentYear,
                            String phone, String error) {
        public boolean hasError() {
            return error != null && !error.isBlank();
        }
    }

    public record ParsedSheet(int totalRows, List<ParsedRow> rows) {}

    public ParsedSheet parse(InputStream input) {
        List<XlsxSheetReader.SheetRow> sheet = new XlsxSheetReader().readRows(input);
        if (sheet.isEmpty()) throw BizException.badRequest("模板为空，请下载标准模板后填写学生信息");

        int headerIndex = -1;
        for (int i = 0; i < sheet.size(); i++) {
            if (sheet.get(i).values().stream().anyMatch(StudentRosterParser::present)) {
                headerIndex = i;
                break;
            }
        }
        if (headerIndex < 0) throw BizException.badRequest("模板为空，请下载标准模板后填写学生信息");

        XlsxSheetReader.SheetRow headerRow = sheet.get(headerIndex);
        String headerError = validateHeader(headerRow.values());
        if (headerError != null) {
            throw BizException.badRequest("第 " + headerRow.rowNumber() + " 行表头不符合标准模板：" + headerError
                    + "。标准表头为：学号、姓名、性别、学院、专业、班级、入学年份、联系电话（选填），"
                    + "请下载最新模板，不要增删列、修改列名或调整顺序。");
        }

        List<ParsedRow> rows = new ArrayList<>();
        Map<String, Integer> firstSeen = new HashMap<>();
        for (int i = headerIndex + 1; i < sheet.size(); i++) {
            XlsxSheetReader.SheetRow source = sheet.get(i);
            List<String> values = source.values();
            if (values.stream().noneMatch(StudentRosterParser::present)) continue;
            if (rows.size() >= MAX_ROWS)
                throw BizException.badRequest("单次导入最多 " + MAX_ROWS + " 行学生记录，请拆分文件后分批导入");

            String number = cell(values, 0);
            String name = cell(values, 1);
            String gender = cell(values, 2);
            String college = cell(values, 3);
            String major = cell(values, 4);
            String clazz = cell(values, 5);
            String yearText = cell(values, 6);
            String phone = cell(values, 7);

            Set<String> errors = new LinkedHashSet<>();
            if (number.isEmpty()) errors.add("学号不能为空");
            else if (!STUDENT_NUMBER.matcher(number).matches()) errors.add("学号格式不合法（4~20 位字母或数字）");
            if (name.isEmpty()) errors.add("姓名不能为空");
            else if (name.length() > 64) errors.add("姓名超出长度限制");

            if (gender.isEmpty()) errors.add("性别不能为空");
            else if (!"男".equals(gender) && !"女".equals(gender)) errors.add("性别只能填写“男”或“女”");

            if (college.isEmpty()) errors.add("学院不能为空");
            else if (college.length() > 128) errors.add("学院超出长度限制");
            if (major.isEmpty()) errors.add("专业不能为空");
            else if (major.length() > 128) errors.add("专业超出长度限制");
            if (clazz.isEmpty()) errors.add("班级不能为空");
            else if (clazz.length() > 128) errors.add("班级超出长度限制");

            Integer year = null;
            if (yearText.isEmpty()) {
                errors.add("入学年份不能为空");
            } else {
                String digits = yearText.endsWith("年") ? yearText.substring(0, yearText.length() - 1).trim() : yearText;
                if (!digits.matches("\\d{4}")) errors.add("入学年份应为 4 位数字，如 2026");
                else {
                    year = Integer.parseInt(digits);
                    if (year < 1900 || year > 2100) errors.add("入学年份应在 1900~2100 之间");
                }
            }

            // 联系电话选填：填写了才校验手机号格式。
            if (!phone.isEmpty() && !PHONE.matcher(phone).matches())
                errors.add("联系电话格式不正确（11 位手机号），或留空");

            if (!number.isEmpty()) {
                Integer first = firstSeen.putIfAbsent(number, source.rowNumber());
                if (first != null) errors.add("学号在文件内重复（首次出现在第 " + first + " 行）");
            }

            rows.add(new ParsedRow(source.rowNumber(), number, name, gender, college, major, clazz, year,
                    phone.isEmpty() ? null : phone, errors.isEmpty() ? null : String.join("；", errors)));
        }
        if (rows.isEmpty())
            throw BizException.badRequest("模板中没有有效数据行，请在第 2 行起填写学生信息后重新上传");
        return new ParsedSheet(rows.size(), rows);
    }

    /** 返回 null 表示表头完全符合标准模板，否则返回具体差异描述。 */
    static String validateHeader(List<String> values) {
        List<String> actual = new ArrayList<>();
        for (String value : values) actual.add(value == null ? "" : value.trim());
        // 忽略尾部空列：Excel 常在右侧保留空单元格。
        while (!actual.isEmpty() && actual.get(actual.size() - 1).isEmpty()) actual.remove(actual.size() - 1);
        if (actual.isEmpty()) return "表头为空";
        if (actual.size() < HEADERS.size()) {
            List<String> missing = HEADERS.subList(actual.size(), HEADERS.size());
            return "缺少列：第 " + (actual.size() + 1) + " 列起应为 " + String.join("、", missing);
        }
        if (actual.size() > HEADERS.size()) {
            return "多出 " + (actual.size() - HEADERS.size()) + " 列（第 " + (HEADERS.size() + 1) + " 列起应为空）";
        }
        for (int i = 0; i < HEADERS.size(); i++) {
            if (!HEADERS.get(i).equals(actual.get(i))) {
                return "第 " + (i + 1) + " 列应为“" + HEADERS.get(i) + "”，实际为“"
                        + (actual.get(i).isEmpty() ? "（空）" : actual.get(i)) + "”";
            }
        }
        return null;
    }

    private static String cell(List<String> values, int index) {
        if (values == null || index >= values.size() || values.get(index) == null) return "";
        return values.get(index).trim();
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
