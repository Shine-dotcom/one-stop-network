package com.example.one_stop_network.survey.export;

import java.text.Normalizer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 问卷导出文件命名规则。
 *
 * <p>统一入口，前端建议名与后端最终名都走同一套规则，避免两边过滤口径不一致：</p>
 * <ul>
 *   <li>去除 Windows / Linux 系统保留字符 {@code \ / : * ? " < > |} 与控制字符；</li>
 *   <li>折叠空白、去掉首尾点与空格，避免生成隐藏文件或不可用文件名；</li>
 *   <li>长度按 Unicode 码点截断（默认 60），给扩展名与序号留出余量；</li>
 *   <li>过滤后为空时回退到「问卷名称 + 导出时间」默认命名；</li>
 *   <li>命中 CON、PRN 等 Windows 保留设备名时自动加前缀，不影响导出。</li>
 * </ul>
 */
public final class SurveyExportNaming {

    /** 不含扩展名的文件主名最大长度。 */
    public static final int MAX_BASE_LENGTH = 60;

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss").withZone(ZONE);
    private static final Pattern ILLEGAL = Pattern.compile("[\\\\/:*?\"<>|]");
    private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern EDGE_DOTS_OR_SPACES = Pattern.compile("^[. ]+|[. ]+$");
    private static final Set<String> RESERVED_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

    private SurveyExportNaming() {}

    /** 过滤非法字符、折叠空白、去首尾点，并按码点截断到 {@link #MAX_BASE_LENGTH}。 */
    public static String sanitize(String raw) {
        if (raw == null) return "";
        String value = Normalizer.normalize(raw, Normalizer.Form.NFC);
        value = CONTROL.matcher(value).replaceAll("");
        value = ILLEGAL.matcher(value).replaceAll("");
        value = WHITESPACE.matcher(value).replaceAll(" ").strip();
        value = EDGE_DOTS_OR_SPACES.matcher(value).replaceAll("");
        if (value.codePointCount(0, value.length()) > MAX_BASE_LENGTH) {
            int end = value.offsetByCodePoints(0, MAX_BASE_LENGTH);
            value = EDGE_DOTS_OR_SPACES.matcher(value.substring(0, end).strip()).replaceAll("");
        }
        if (value.isEmpty()) return "";
        // Windows 保留设备名不区分大小写，直接前置下划线即可继续导出。
        String upper = value.toUpperCase(Locale.ROOT);
        return RESERVED_NAMES.contains(upper) ? "_" + value : value;
    }

    /** 默认命名：「问卷名称 + 导出时间」，如 学生满意度问卷_20261130_205321。 */
    public static String defaultBaseName(String surveyTitle, Instant now) {
        String title = sanitize(surveyTitle);
        if (title.isBlank()) title = "问卷导出";
        Instant moment = now == null ? Instant.now() : now;
        String stamp = STAMP.format(moment);
        // 先给时间戳留出预算，避免长问卷名把导出时间截掉。
        title = truncate(title, Math.max(1, MAX_BASE_LENGTH - stamp.length() - 1));
        return sanitize(title + "_" + stamp);
    }

    /**
     * 解析最终文件主名：自定义名先过滤非法字符，为空则回退默认名；
     * 用户在输入框里连扩展名一起写了也不会生成 {@code xx.xlsx.xlsx}。
     */
    public static String resolveBaseName(String requested, String surveyTitle, Instant now) {
        String custom = stripKnownExtension(sanitize(requested));
        return custom.isBlank() ? defaultBaseName(surveyTitle, now) : custom;
    }

    /** 批量打包时给包内文件加两位序号，如 问卷_20261130_205321_01_统计报表.xlsx。 */
    public static String withSequence(String base, int sequence, String label, String extension) {
        String safeBase = sanitize(base);
        if (safeBase.isBlank()) safeBase = "问卷导出";
        StringBuilder name = new StringBuilder(safeBase)
                .append('_').append(String.format(Locale.ROOT, "%02d", Math.max(1, sequence)));
        String tag = sanitize(label);
        if (!tag.isBlank()) name.append('_').append(tag);
        return withExtension(name.toString(), extension);
    }

    /** 补扩展名；扩展名可传 {@code xlsx} 或 {@code .xlsx}。 */
    public static String withExtension(String base, String extension) {
        String safeBase = base == null ? "" : base;
        String ext = extension == null ? "" : extension.strip();
        if (ext.isEmpty()) return safeBase;
        if (!ext.startsWith(".")) ext = "." + ext;
        return safeBase + ext;
    }

    private static String stripKnownExtension(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        for (String ext : List.of(".xlsx", ".xls", ".zip", ".png", ".csv")) {
            if (lower.endsWith(ext)) {
                return value.substring(0, value.length() - ext.length()).strip();
            }
        }
        return value;
    }

    private static String truncate(String value, int maxCodePoints) {
        if (value.codePointCount(0, value.length()) <= maxCodePoints) return value;
        return value.substring(0, value.offsetByCodePoints(0, maxCodePoints));
    }
}
