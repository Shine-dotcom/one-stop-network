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
 * 教师名单导入模板解析器。表头固定为：
 * 工号、姓名、性别、学院、职称（选填）、职务（选填）、联系电话（选填）、邮箱（选填）。
 *
 * <p>与学生名单导入一致：表头缺失、改名、加列或调序直接拒绝，不做宽松匹配。
 * 职称/职务为自由文本；学院不做字典强校验（师资可能跨学院），只做长度校验。</p>
 */
public class TeacherRosterParser {

    public static final List<String> HEADERS =
            List.of("工号", "姓名", "性别", "学院", "职称", "职务", "联系电话", "邮箱");

    private static final Pattern EMPLOYEE_NO = Pattern.compile("[0-9A-Za-z-]{3,20}");
    private static final Pattern PHONE = Pattern.compile("1[3-9]\\d{9}");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[A-Za-z]{2,}");
    private static final int MAX_ROWS = 2000;

    public record ParsedRow(int rowNumber, String employeeNo, String name, String gender, String college,
                            String title, String position, String phone, String email, String error) {
        public boolean hasError() {
            return error != null && !error.isBlank();
        }
    }

    public record ParsedSheet(int totalRows, List<ParsedRow> rows) {}

    public ParsedSheet parse(InputStream input) {
        List<XlsxSheetReader.SheetRow> sheet = new XlsxSheetReader().readRows(input);
        if (sheet.isEmpty()) throw BizException.badRequest("模板为空，请下载教师标准模板后填写");

        int headerIndex = -1;
        for (int i = 0; i < sheet.size(); i++) {
            if (sheet.get(i).values().stream().anyMatch(TeacherRosterParser::present)) {
                headerIndex = i;
                break;
            }
        }
        if (headerIndex < 0) throw BizException.badRequest("模板为空，请下载教师标准模板后填写");

        XlsxSheetReader.SheetRow headerRow = sheet.get(headerIndex);
        String headerError = validateHeader(headerRow.values());
        if (headerError != null) {
            throw BizException.badRequest("第 " + headerRow.rowNumber() + " 行表头不符合教师标准模板：" + headerError
                    + "。标准表头为：工号、姓名、性别、学院、职称（选填）、职务（选填）、联系电话（选填）、邮箱（选填），"
                    + "请下载最新模板，不要增删列、修改列名或调整顺序。");
        }

        List<ParsedRow> rows = new ArrayList<>();
        Map<String, Integer> firstSeen = new HashMap<>();
        for (int i = headerIndex + 1; i < sheet.size(); i++) {
            XlsxSheetReader.SheetRow source = sheet.get(i);
            List<String> values = source.values();
            if (values.stream().noneMatch(TeacherRosterParser::present)) continue;
            if (rows.size() >= MAX_ROWS)
                throw BizException.badRequest("单次导入最多 " + MAX_ROWS + " 行教师记录，请拆分文件后分批导入");

            String employeeNo = cell(values, 0);
            String name = cell(values, 1);
            String gender = cell(values, 2);
            String college = cell(values, 3);
            String title = cell(values, 4);
            String position = cell(values, 5);
            String phone = cell(values, 6);
            String email = cell(values, 7);

            Set<String> errors = new LinkedHashSet<>();
            if (employeeNo.isEmpty()) errors.add("工号不能为空");
            else if (!EMPLOYEE_NO.matcher(employeeNo).matches()) errors.add("工号格式不合法（3~20 位字母、数字或短横线）");
            if (name.isEmpty()) errors.add("姓名不能为空");
            else if (name.length() > 64) errors.add("姓名超出长度限制");
            if (gender.isEmpty()) errors.add("性别不能为空");
            else if (!"男".equals(gender) && !"女".equals(gender)) errors.add("性别只能填写“男”或“女”");
            if (college.isEmpty()) errors.add("学院不能为空");
            else if (college.length() > 128) errors.add("学院超出长度限制");
            if (title.length() > 64) errors.add("职称超出长度限制");
            if (position.length() > 64) errors.add("职务超出长度限制");
            if (!phone.isEmpty() && !PHONE.matcher(phone).matches())
                errors.add("联系电话格式不正确（11 位手机号），或留空");
            if (!email.isEmpty() && !EMAIL.matcher(email).matches())
                errors.add("邮箱格式不正确，或留空");

            if (!employeeNo.isEmpty()) {
                Integer first = firstSeen.putIfAbsent(employeeNo, source.rowNumber());
                if (first != null) errors.add("工号在文件内重复（首次出现在第 " + first + " 行）");
            }

            rows.add(new ParsedRow(source.rowNumber(), employeeNo, name, gender, college, title, position,
                    phone.isEmpty() ? null : phone, email.isEmpty() ? null : email,
                    errors.isEmpty() ? null : String.join("；", errors)));
        }
        if (rows.isEmpty())
            throw BizException.badRequest("模板中没有有效数据行，请在第 2 行起填写教师信息后重新上传");
        return new ParsedSheet(rows.size(), rows);
    }

    static String validateHeader(List<String> values) {
        List<String> actual = new ArrayList<>();
        for (String value : values) actual.add(value == null ? "" : value.trim());
        while (!actual.isEmpty() && actual.get(actual.size() - 1).isEmpty()) actual.remove(actual.size() - 1);
        if (actual.isEmpty()) return "表头为空";
        if (actual.size() < HEADERS.size())
            return "缺少列：第 " + (actual.size() + 1) + " 列起应为 "
                    + String.join("、", HEADERS.subList(actual.size(), HEADERS.size()));
        if (actual.size() > HEADERS.size())
            return "多出 " + (actual.size() - HEADERS.size()) + " 列（第 " + (HEADERS.size() + 1) + " 列起应为空）";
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
