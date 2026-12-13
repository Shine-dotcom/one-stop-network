package com.example.one_stop_network.evaluation.export;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.domain.*;
import com.example.one_stop_network.evaluation.material.EvaluationMaterial;
import com.example.one_stop_network.evaluation.material.EvaluationMaterialRepository;
import com.example.one_stop_network.evaluation.material.MaterialStatus;
import com.example.one_stop_network.evaluation.repository.EvaluationPeriodRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationSubmissionRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.security.CurrentUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 申报清单导出与导出留痕。
 *
 * <p>清单由服务端生成 .xlsx，先登记文件标识再通过下载链接交付；
 * 每次成功导出都写一条只追加的审计日志，包含角色、账号、时间、筛选条件、
 * 字段范围、条目数量与文件标识。</p>
 */
@Service
public class EvaluationSubmissionExportService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZONE);
    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZONE);
    private static final String XLSX_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final int MAX_ROWS = 10000;

    /** 固定字段顺序。角色只决定字段子集，不改变列顺序，便于对账。 */
    private static final LinkedHashMap<String, String> FIELD_LABELS = new LinkedHashMap<>();
    static {
        FIELD_LABELS.put("STUDENT_NAME", "学生姓名");
        FIELD_LABELS.put("STUDENT_NUMBER", "学号");
        FIELD_LABELS.put("CLASS_NAME", "班级");
        FIELD_LABELS.put("PROJECT", "申报项目");
        FIELD_LABELS.put("CATEGORY", "申报类别");
        FIELD_LABELS.put("CONTENT", "填报内容");
        FIELD_LABELS.put("MATERIALS", "上传材料清单");
        FIELD_LABELS.put("STATUS", "当前状态");
        FIELD_LABELS.put("SUBMITTED_AT", "提交时间");
        FIELD_LABELS.put("REVIEWER", "审核人");
        FIELD_LABELS.put("CONCLUSION", "审核结论与理由");
        FIELD_LABELS.put("SCORE", "审核分数");
        FIELD_LABELS.put("REVIEWER_ACCOUNT", "审核人账号");
        FIELD_LABELS.put("SUBMISSION_ID", "申报ID");
    }

    private final EvaluationPeriodRepository periods;
    private final EvaluationSubmissionRepository submissions;
    private final EvaluationStudentRepository students;
    private final EvaluationMaterialRepository materials;
    private final UserRepository users;
    private final EvaluationExportLogRepository logs;
    private final EvaluationExportFileRepository files;
    private final EvaluationAccess access;

    @Value("${evaluation.export.file-ttl-hours:168}")
    private long fileTtlHours = 168;

    public EvaluationSubmissionExportService(EvaluationPeriodRepository periods, EvaluationSubmissionRepository submissions,
            EvaluationStudentRepository students, EvaluationMaterialRepository materials, UserRepository users,
            EvaluationExportLogRepository logs, EvaluationExportFileRepository files, EvaluationAccess access) {
        this.periods = periods;
        this.submissions = submissions;
        this.students = students;
        this.materials = materials;
        this.users = users;
        this.logs = logs;
        this.files = files;
        this.access = access;
    }

    public record ExportRequest(String academicYear, String className, Long periodId,
                                ReviewStatus status, EvaluationCategory category) {}
    public record ExportResult(String fileId, String filename, int rowCount, List<String> fields,
                               String filters, String downloadUrl, Instant createdAt, Instant expiresAt) {}
    public record ExportMeta(String role, String roleLabel, boolean wholeYearAllowed, List<String> fields,
                             String scopeHint) {}
    public record ExportLogQuery(String account, String exportType, Instant from, Instant to) {}

    @Transactional(readOnly = true)
    public ExportMeta meta() {
        access.requireSubmissionListExport();
        var user = access.current();
        String role = roleOf(user);
        return new ExportMeta(role, roleLabel(role), access.exportWholeYearAllowed(),
                fieldsFor(role).stream().map(FIELD_LABELS::get).toList(),
                access.exportWholeYearAllowed()
                        ? "校领导/超管可按学年导出全部班级，也可指定单个班级"
                        : "辅导员仅可导出单个班级，请先选择班级");
    }

    @Transactional
    public ExportResult createSubmissionList(ExportRequest request) {
        access.requireSubmissionListExport();
        CurrentUser user = access.current();
        String role = roleOf(user);

        EvaluationPeriod selectedPeriod = null;
        if (request != null && request.periodId() != null) {
            selectedPeriod = periods.findById(request.periodId())
                    .orElseThrow(() -> BizException.notFound("申报周期"));
        }
        String academicYear = firstNonBlank(request == null ? null : request.academicYear(),
                selectedPeriod == null ? null : selectedPeriod.getAcademicYear());
        String className = firstNonBlank(request == null ? null : request.className(),
                selectedPeriod == null ? null : selectedPeriod.getClassName());
        if (academicYear == null) throw BizException.badRequest("请指定导出学年");
        if (className == null && !access.exportWholeYearAllowed()) {
            throw BizException.badRequest("辅导员/班主任仅可导出本班清单，请指定班级");
        }
        // 班主任只能导出绑定班级；其它角色 requireClassAccess 恒通过。
        if (className != null) access.requireClassAccess(className);

        List<EvaluationPeriod> scopes = className == null
                ? periods.findByAcademicYearOrderByClassNameAsc(academicYear)
                : periods.findByAcademicYearAndClassNameOrderByIdAsc(academicYear, className);
        if (scopes.isEmpty()) throw BizException.badRequest("所选学年/班级没有申报周期");

        List<EvaluationSubmission> rows = new ArrayList<>();
        for (EvaluationPeriod period : scopes) {
            for (EvaluationSubmission row : submissions.findActiveByPeriodId(period.getId())) {
                if (request != null && request.status() != null && row.getStatus() != request.status()) continue;
                if (request != null && request.category() != null && row.getCategory() != request.category()) continue;
                rows.add(row);
            }
        }
        if (rows.size() > MAX_ROWS) {
            throw BizException.badRequest("单次导出最多 " + MAX_ROWS + " 条，请缩小筛选范围");
        }
        rows.sort(Comparator.comparing(EvaluationSubmission::getPeriodId, Comparator.nullsLast(Long::compareTo))
                .thenComparing(EvaluationSubmission::getStudentId, Comparator.nullsLast(Long::compareTo))
                .thenComparing(EvaluationSubmission::getId));

        Map<Long, EvaluationPeriod> periodById = scopes.stream()
                .collect(Collectors.toMap(EvaluationPeriod::getId, Function.identity(), (a, b) -> a));
        Map<Long, EvaluationStudent> studentById = students.findAllById(
                        rows.stream().map(EvaluationSubmission::getStudentId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(EvaluationStudent::getId, Function.identity()));
        Set<Long> userIds = new HashSet<>();
        studentById.values().forEach(s -> { if (s.getUserId() != null) userIds.add(s.getUserId()); });
        rows.stream().map(EvaluationSubmission::getReviewerId).filter(Objects::nonNull).forEach(userIds::add);
        Map<Long, User> userById = users.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, String> materialSummary = new HashMap<>();
        for (EvaluationSubmission row : rows) {
            List<EvaluationMaterial> list = materials.findActiveBySubmissionId(row.getId());
            materialSummary.put(row.getId(), list.isEmpty() ? "无"
                    : list.stream().map(m -> safe(m.getFilename()) + "（" + materialStatusLabel(m.getStatus()) + "）")
                            .collect(Collectors.joining("；")));
        }

        List<String> fields = fieldsFor(role);
        List<String> headers = fields.stream().map(FIELD_LABELS::get).toList();
        String filters = filterSummary(academicYear, className, request == null ? null : request.status(),
                request == null ? null : request.category());
        String fileId = "EXP-" + UUID.randomUUID();
        String filename = "综合素质测评申报清单_" + academicYear
                + (className == null ? "_全部班级" : "_" + safeFilename(className))
                + "_" + FILE_STAMP.format(Instant.now()) + ".xlsx";

        List<List<String>> sheetRows = new ArrayList<>();
        sheetRows.add(List.of("上饶师范学院数字技术应用产业学院 综合素质测评申报清单"));
        sheetRows.add(List.of("导出人：" + displayName(user) + "（" + roleLabel(role) + "）    导出时间：" + TIME.format(Instant.now())));
        sheetRows.add(List.of(filters));
        sheetRows.add(List.of("共 " + rows.size() + " 条    文件标识：" + fileId));
        sheetRows.add(headers);
        for (EvaluationSubmission row : rows) {
            EvaluationStudent student = studentById.get(row.getStudentId());
            User studentUser = student == null ? null : userById.get(student.getUserId());
            User reviewer = row.getReviewerId() == null ? null : userById.get(row.getReviewerId());
            EvaluationPeriod period = periodById.get(row.getPeriodId());
            sheetRows.add(fields.stream().map(field -> fieldValue(field, row, student, studentUser, reviewer, period,
                    materialSummary.getOrDefault(row.getId(), "无"))).toList());
        }

        String description = "导出人：" + displayName(user) + "；导出时间：" + TIME.format(Instant.now())
                + "；" + filters + "；文件标识：" + fileId;
        byte[] content = SubmissionListExcelWriter.workbook("申报清单", sheetRows,
                new SubmissionListExcelWriter.Metadata(displayName(user), "综合素质测评申报清单", description, Instant.now()));

        Instant now = Instant.now();
        EvaluationExportFile file = new EvaluationExportFile();
        file.setFileId(fileId);
        file.setFilename(filename);
        file.setContentType(XLSX_CONTENT_TYPE);
        file.setContent(content);
        file.setExporterId(user.id());
        file.setExpiresAt(now.plusSeconds(Math.max(1, fileTtlHours) * 3600));
        files.save(file);

        saveLog(fileId, "SUBMISSION_LIST", user, filters, String.join("、", headers), rows.size(), filename);
        return new ExportResult(fileId, filename, rows.size(), headers, filters,
                "/api/evaluation/submissions/exports/" + fileId + "/download",
                now, file.getExpiresAt());
    }

    @Transactional(readOnly = true)
    public ExportFilePayload download(String fileId) {
        EvaluationExportFile file = files.findByFileId(fileId)
                .orElseThrow(() -> BizException.notFound("导出文件"));
        CurrentUser user = access.current();
        if (!user.id().equals(file.getExporterId()) && !access.admin()) {
            throw BizException.forbidden("仅导出人本人或管理员可下载该文件");
        }
        if (file.getExpiresAt() != null && Instant.now().isAfter(file.getExpiresAt())) {
            throw BizException.conflict("下载链接已过期，请重新导出");
        }
        return new ExportFilePayload(file.getFilename(), file.getContentType(), file.getContent());
    }

    public record ExportFilePayload(String filename, String contentType, byte[] content) {}

    /** 旧版 CSV 直接下载接口也登记留痕；文件内容由调用方直接返回。 */
    @Transactional
    public String recordLegacyExport(String exportType, String filters, String fieldScope, int rowCount, String filename) {
        CurrentUser user = access.current();
        String fileId = "LEGACY-" + UUID.randomUUID();
        saveLog(fileId, exportType, user, filters, fieldScope, rowCount, filename);
        return fileId;
    }

    @Transactional(readOnly = true)
    public List<EvaluationExportLog> searchLogs(ExportLogQuery query) {
        access.requireAdmin();
        List<EvaluationExportLog> source = query != null && query.from() != null && query.to() != null
                ? logs.findTop500ByCreatedAtBetweenOrderByCreatedAtDescIdDesc(query.from(), query.to())
                : logs.findTop500ByOrderByCreatedAtDescIdDesc();
        String account = query == null || query.account() == null ? null : query.account().strip().toLowerCase(Locale.ROOT);
        String type = query == null || query.exportType() == null ? null : query.exportType().strip().toUpperCase(Locale.ROOT);
        return source.stream()
                .filter(log -> account == null || account.isEmpty()
                        || (log.getExporterAccount() != null && log.getExporterAccount().toLowerCase(Locale.ROOT).contains(account))
                        || (log.getExporterName() != null && log.getExporterName().toLowerCase(Locale.ROOT).contains(account)))
                .filter(log -> type == null || type.isEmpty() || type.equals(log.getExportType()))
                .toList();
    }

    private void saveLog(String fileId, String exportType, CurrentUser user, String filters,
                         String fieldScope, int rowCount, String filename) {
        EvaluationExportLog log = new EvaluationExportLog();
        log.setFileId(fileId);
        log.setExportType(exportType);
        log.setExporterId(user.id());
        log.setExporterAccount(user.account());
        log.setExporterName(user.name());
        log.setExporterRole(user.authorities() == null ? roleOf(user)
                : String.join(",", new TreeSet<>(user.authorities())));
        log.setFilters(limit(filters, 1000));
        log.setFieldScope(limit(fieldScope, 1000));
        log.setRowCount(rowCount);
        log.setFilename(limit(filename, 255));
        logs.save(log);
    }

    private static String fieldValue(String field, EvaluationSubmission row, EvaluationStudent student,
                                     User studentUser, User reviewer, EvaluationPeriod period,
                                     String materialList) {
        return switch (field) {
            case "STUDENT_NAME" -> studentUser == null ? "—" : safe(studentUser.getDisplayName());
            case "STUDENT_NUMBER" -> student == null ? "—" : safe(student.getStudentNumber());
            case "CLASS_NAME" -> student == null ? "—" : safe(student.getClassName());
            case "PROJECT" -> safe(row.getTitle());
            case "CATEGORY" -> categoryLabel(row.getCategory());
            case "CONTENT" -> safe(row.getDescription());
            case "MATERIALS" -> materialList;
            case "STATUS" -> row.getStatus() == null ? "—" : row.getStatus().getLabel();
            case "SUBMITTED_AT" -> TIME.format(row.getCreatedAt() != null ? row.getCreatedAt() : row.getUpdatedAt() == null ? Instant.EPOCH : row.getUpdatedAt());
            case "REVIEWER" -> reviewer == null ? "—" : safe(reviewer.getDisplayName());
            case "CONCLUSION" -> conclusion(row);
            case "SCORE" -> row.getApprovedScore() == null ? "—" : row.getApprovedScore().stripTrailingZeros().toPlainString();
            case "REVIEWER_ACCOUNT" -> reviewer == null ? "—" : safe(reviewer.getUsername());
            case "SUBMISSION_ID" -> row.getId() == null ? "—" : String.valueOf(row.getId());
            default -> "";
        };
    }

    private static String conclusion(EvaluationSubmission row) {
        String status = row.getStatus() == null ? "—" : row.getStatus().getLabel();
        String reason = row.getRejectionReason();
        if (row.getStatus() == ReviewStatus.APPROVED && row.getApprovedScore() != null) {
            status += "（计分 " + row.getApprovedScore().stripTrailingZeros().toPlainString() + "）";
        }
        return reason == null || reason.isBlank() ? status : status + "；理由：" + reason;
    }

    private static String materialStatusLabel(MaterialStatus status) {
        if (status == null) return "未知";
        return switch (status) {
            case PROCESSING -> "水印生成中";
            case READY -> "已加水印";
            case FAILED -> "水印失败";
        };
    }

    private static String categoryLabel(EvaluationCategory category) {
        if (category == null) return "—";
        return switch (category) {
            case MORAL -> "德育";
            case ACADEMIC -> "智育";
            case PHYSICAL_MENTAL -> "身心";
            case AESTHETIC -> "美育";
            case LABOR -> "劳育";
        };
    }

    private static String filterSummary(String academicYear, String className, ReviewStatus status,
                                        EvaluationCategory category) {
        return "筛选条件：学年=" + academicYear
                + "；班级=" + (className == null ? "全部班级" : className)
                + "；审核状态=" + (status == null ? "全部状态" : status.getLabel())
                + "；申报类别=" + (category == null ? "全部类别" : categoryLabel(category));
    }

    private static List<String> fieldsFor(String role) {
        List<String> base = List.of("STUDENT_NAME", "STUDENT_NUMBER", "CLASS_NAME", "PROJECT", "CATEGORY",
                "CONTENT", "MATERIALS", "STATUS", "SUBMITTED_AT", "REVIEWER", "CONCLUSION");
        if ("SCHOOL_LEADER".equals(role)) {
            List<String> fields = new ArrayList<>(base);
            fields.add("SCORE");
            return List.copyOf(fields);
        }
        if ("SUPER_ADMIN".equals(role)) {
            List<String> fields = new ArrayList<>(base);
            fields.add("SCORE");
            fields.add("REVIEWER_ACCOUNT");
            fields.add("SUBMISSION_ID");
            return List.copyOf(fields);
        }
        return base;
    }

    private static String roleOf(CurrentUser user) {
        if (user.hasRole(RoleType.SUPER_ADMIN)) return "SUPER_ADMIN";
        if (user.hasRole(RoleType.SCHOOL_LEADER)) return "SCHOOL_LEADER";
        if (user.hasRole(RoleType.ADMIN)) return "ADMIN";
        if (user.hasRole(RoleType.COUNSELOR)) return "COUNSELOR";
        if (user.hasRole(RoleType.HEAD_TEACHER)) return "HEAD_TEACHER";
        if (user.hasRole(RoleType.TEACHER)) return "TEACHER";
        return "STUDENT";
    }

    private static String roleLabel(String role) {
        return switch (role) {
            case "SUPER_ADMIN" -> "超级管理员";
            case "SCHOOL_LEADER" -> "校领导";
            case "ADMIN" -> "管理员";
            case "COUNSELOR" -> "辅导员";
            case "HEAD_TEACHER" -> "班主任";
            case "TEACHER" -> "审核老师";
            default -> "学生";
        };
    }

    private static String displayName(CurrentUser user) {
        return user.name() == null || user.name().isBlank() ? user.account() : user.name();
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) return first.strip();
        if (second != null && !second.isBlank()) return second.strip();
        return null;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String safeFilename(String value) {
        return value.replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
    }

    private static String limit(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
