package com.example.one_stop_network.evaluation.audit;

import com.example.one_stop_network.evaluation.domain.EvaluationPeriod;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.domain.EvaluationSubmission;
import com.example.one_stop_network.evaluation.grade.domain.EvaluationGradeImport;
import com.example.one_stop_network.evaluation.material.EvaluationMaterial;
import com.example.one_stop_network.evaluation.material.WatermarkStyle;
import com.example.one_stop_network.evaluation.roster.StudentImportBatch;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 生成审计日志所需的变更前后快照与字段级差异。
 *
 * <p>快照使用稳定的 JSON 字符串而非序列化整个实体，避免懒加载关联、循环引用
 * 和大字段（材料二进制）进入日志；每个字段与整体都有长度上限。</p>
 */
public final class AuditSnapshots {
    private static final int FIELD_MAX = 1200;
    private static final int JSON_MAX = 7800;
    private static final int DIFF_MAX = 3800;

    private AuditSnapshots() {}

    public static LinkedHashMap<String, String> of(Object... keyValues) {
        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            map.put(String.valueOf(keyValues[i]), text(keyValues[i + 1], FIELD_MAX));
        }
        return map;
    }

    public static LinkedHashMap<String, String> submission(EvaluationSubmission row) {
        if (row == null) return of();
        return of(
                "id", row.getId(),
                "studentId", row.getStudentId(),
                "periodId", row.getPeriodId(),
                "category", row.getCategory(),
                "title", row.getTitle(),
                "description", row.getDescription(),
                "status", row.getStatus(),
                "approvedScore", number(row.getApprovedScore()),
                "rejectionReason", row.getRejectionReason(),
                "rejectionReasonCodes", row.getRejectionReasonCodes(),
                "duplicateOfId", row.getDuplicateOfId(),
                "reviewerId", row.getReviewerId(),
                "reviewedAt", row.getReviewedAt(),
                "updatedAt", row.getUpdatedAt(),
                "deleted", row.isDeleted(),
                "deleteReason", row.getDeleteReason());
    }

    public static LinkedHashMap<String, String> material(EvaluationMaterial item) {
        if (item == null) return of();
        return of(
                "id", item.getId(),
                "submissionId", item.getSubmissionId(),
                "filename", item.getFilename(),
                "contentType", item.getContentType(),
                "size", item.getSize(),
                "status", item.getStatus(),
                "failureReason", item.getFailureReason(),
                "createdAt", item.getCreatedAt(),
                "deleted", item.isDeleted());
    }

    public static LinkedHashMap<String, String> period(EvaluationPeriod p) {
        if (p == null) return of();
        return of(
                "id", p.getId(),
                "academicYear", p.getAcademicYear(),
                "className", p.getClassName(),
                "term", p.getTerm(),
                "status", p.getStatus(),
                "openAt", p.getOpenAt(),
                "closeAt", p.getCloseAt(),
                "openedAt", p.getOpenedAt(),
                "closedAt", p.getClosedAt(),
                "reminderHours", p.getReminderHours(),
                "reminderSentAt", p.getReminderSentAt(),
                "archived", p.isArchived());
    }

    public static LinkedHashMap<String, String> student(EvaluationStudent s) {
        if (s == null) return of();
        return of(
                "id", s.getId(),
                "userId", s.getUserId(),
                "studentNumber", s.getStudentNumber(),
                "className", s.getClassName(),
                "college", s.getCollege(),
                "major", s.getMajor(),
                "gender", s.getGender(),
                "enrollmentYear", s.getEnrollmentYear(),
                "phone", s.getPhone(),
                "rosterActive", s.isRosterActive(),
                "graduatedFrozen", s.isGraduatedFrozen(),
                "frozenAt", s.getFrozenAt(),
                "frozenReason", s.getFrozenReason());
    }

    public static LinkedHashMap<String, String> studentImport(StudentImportBatch b) {
        if (b == null) return of();
        return of(
                "id", b.getId(),
                "originalFilename", b.getOriginalFilename(),
                "fileSha256", b.getFileSha256(),
                "fileSize", b.getFileSize(),
                "mode", b.getMode(),
                "duplicatePolicy", b.getDuplicatePolicy(),
                "status", b.getStatus(),
                "totalRows", b.getTotalRows(),
                "newRows", b.getNewRows(),
                "updateRows", b.getUpdateRows(),
                "skipRows", b.getSkipRows(),
                "errorRows", b.getErrorRows(),
                "removeRows", b.getRemoveRows(),
                "createdRows", b.getCreatedRows(),
                "updatedRows", b.getUpdatedRows(),
                "skippedRows", b.getSkippedRows(),
                "removedRows", b.getRemovedRows(),
                "uploadedBy", b.getUploadedBy(),
                "confirmedAt", b.getConfirmedAt());
    }

    public static LinkedHashMap<String, String> gradeImport(EvaluationGradeImport b) {
        if (b == null) return of();
        return of(
                "id", b.getId(),
                "academicYear", b.getAcademicYear(),
                "className", b.getClassName(),
                "term", b.getTerm(),
                "originalFilename", b.getOriginalFilename(),
                "status", b.getStatus(),
                "totalRows", b.getTotalRows(),
                "validRows", b.getValidRows(),
                "errorRows", b.getErrorRows(),
                "unknownStudents", b.getUnknownStudents(),
                "deleted", b.isDeleted());
    }

    public static LinkedHashMap<String, String> watermarkStyle(WatermarkStyle s) {
        if (s == null) return of();
        return of(
                "position", s.getPosition(),
                "opacity", s.getOpacity(),
                "fontSize", s.getFontSize(),
                "angle", s.getAngle(),
                "color", s.getColor(),
                "tileGap", s.getTileGap(),
                "extraText", s.getExtraText(),
                "updatedAt", s.getUpdatedAt(),
                "updatedBy", s.getUpdatedBy());
    }

    public static String json(Map<String, String> values) {
        if (values == null || values.isEmpty()) return null;
        StringBuilder out = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (!first) out.append(',');
            first = false;
            out.append(quote(entry.getKey())).append(':').append(quote(text(entry.getValue(), FIELD_MAX)));
            if (out.length() >= JSON_MAX) {
                out.append(",\"_truncated\":\"true\"");
                break;
            }
        }
        out.append('}');
        return out.length() <= JSON_MAX + 64 ? out.toString() : truncate(out.toString(), JSON_MAX);
    }

    /** 仅输出真正发生变化的字段，字段值为 {@code {"before":"…","after":"…"}}。 */
    public static String diff(Map<String, String> before, Map<String, String> after) {
        if (before == null || after == null) return null;
        LinkedHashMap<String, String> keys = new LinkedHashMap<>();
        keys.putAll(before);
        for (String key : after.keySet()) keys.putIfAbsent(key, null);
        StringBuilder out = new StringBuilder("{");
        boolean first = true;
        for (String key : keys.keySet()) {
            String oldValue = before.get(key);
            String newValue = after.get(key);
            if (java.util.Objects.equals(oldValue, newValue)) continue;
            if (!first) out.append(',');
            first = false;
            out.append(quote(key)).append(":{\"before\":")
                    .append(quote(text(oldValue, FIELD_MAX)))
                    .append(",\"after\":")
                    .append(quote(text(newValue, FIELD_MAX)))
                    .append('}');
            if (out.length() >= DIFF_MAX) {
                out.append(",\"_truncated\":\"true\"");
                break;
            }
        }
        out.append('}');
        if (first) return null;
        return out.length() <= DIFF_MAX + 64 ? out.toString() : truncate(out.toString(), DIFF_MAX);
    }

    public static String reason(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part == null || part.isBlank()) continue;
            if (sb.length() > 0) sb.append("；");
            sb.append(part.strip());
        }
        return sb.isEmpty() ? null : text(sb.toString(), 1000);
    }

    private static String number(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }

    private static String text(Object value, int max) {
        if (value == null) return null;
        String result = String.valueOf(value);
        return result.length() <= max ? result : result.substring(0, max) + "…";
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    private static String quote(String value) {
        if (value == null) return "null";
        StringBuilder out = new StringBuilder(value.length() + 2);
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (ch < 0x20) out.append(String.format("\\u%04x", (int) ch));
                    else out.append(ch);
                }
            }
        }
        out.append('"');
        return out.toString();
    }
}
