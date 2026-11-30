package com.example.one_stop_network.evaluation.audit;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.domain.EvaluationPeriod;
import com.example.one_stop_network.evaluation.domain.EvaluationSubmission;
import com.example.one_stop_network.evaluation.repository.EvaluationPeriodRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationSubmissionRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.security.CurrentUser;
import jakarta.persistence.criteria.Predicate;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 综测审计日志服务。
 *
 * <p>职责：结构化记录（审核/删除/修改等）、管理员检索与导出、按学年归档统计、
 * 以及每次读取审计日志时的二次访问留痕。审计日志本身没有任何编辑或删除入口。</p>
 */
@Service
public class EvaluationAuditService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZONE);
    private static final Pattern YEAR = Pattern.compile("(\\d{4})");
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_EXPORT_ROWS = 10000;

    private final EvaluationAuditLogRepository logs;
    private final EvaluationAuditAccessLogRepository accessLogs;
    private final EvaluationPeriodRepository periods;
    private final EvaluationSubmissionRepository submissions;
    private final EvaluationAccess access;

    @Value("${evaluation.audit.retention-years:5}")
    private int retentionYears = 5;

    @Value("${evaluation.audit.export-max-rows:10000}")
    private int exportMaxRows = MAX_EXPORT_ROWS;

    public EvaluationAuditService(EvaluationAuditLogRepository logs, EvaluationAuditAccessLogRepository accessLogs,
                                  EvaluationPeriodRepository periods, EvaluationSubmissionRepository submissions,
                                  EvaluationAccess access) {
        this.logs = logs;
        this.accessLogs = accessLogs;
        this.periods = periods;
        this.submissions = submissions;
        this.access = access;
    }

    /* ==================== 写入 ==================== */

    /**
     * 追加一条审计日志。业务事务内调用时与业务数据同事务提交，避免“业务回滚但日志留下”。
     * 定时任务用 {@link AuditEntry#system()} 标记，记录为系统任务。
     */
    public Long record(AuditEntry entry) {
        if (entry == null) throw new IllegalArgumentException("审计日志参数不能为空");
        EvaluationAuditLog log = new EvaluationAuditLog();
        log.setOperationType(entry.getOperation().name());
        log.setCategory(entry.getOperation().getCategory());
        log.setObjectType(entry.getObjectType() == null ? entry.getOperation().getObjectType() : entry.getObjectType());
        log.setObjectId(entry.getObjectId());
        log.setSubmissionId(entry.getSubmissionId());
        log.setStudentId(entry.getStudentId());
        log.setPeriodId(entry.getPeriodId());
        log.setAcademicYear(resolveAcademicYear(entry));
        log.setBeforeSnapshot(limit(entry.getBeforeSnapshot(), 9000));
        log.setAfterSnapshot(limit(entry.getAfterSnapshot(), 9000));
        log.setChanges(limit(entry.getChanges(), 5000));
        log.setReason(limit(entry.getReason(), 1000));
        log.setRemark(limit(entry.getRemark(), 2000));
        log.setOccurredAt(Instant.now().truncatedTo(ChronoUnit.SECONDS));
        log.setRetainUntil(retainUntil(log.getAcademicYear()));
        fillActor(log, entry.isSystem());
        return logs.save(log).getId();
    }

    private String resolveAcademicYear(AuditEntry entry) {
        String year = entry.getAcademicYear();
        if (year != null && !year.isBlank()) return year.strip();
        Long periodId = entry.getPeriodId();
        if (periodId == null && entry.getSubmissionId() != null) {
            EvaluationSubmission submission = submissions.findById(entry.getSubmissionId()).orElse(null);
            if (submission != null) periodId = submission.getPeriodId();
        }
        if (periodId == null && entry.getObjectType() == AuditObjectType.PERIOD) periodId = entry.getObjectId();
        if (periodId != null) {
            EvaluationPeriod period = periods.findById(periodId).orElse(null);
            if (period != null) return period.getAcademicYear();
        }
        // 与具体周期无关的操作（学生档案、水印样式等）按操作发生时的学年归档，
        // 保证每条日志都有留存期限，而不是只对申报类日志生效。
        LocalDate today = LocalDate.now(ZONE);
        int startYear = today.getMonthValue() >= 9 ? today.getYear() : today.getYear() - 1;
        return startYear + "-" + (startYear + 1);
    }

    private Instant retainUntil(String academicYear) {
        if (academicYear == null || academicYear.isBlank()) return null;
        Matcher matcher = YEAR.matcher(academicYear);
        List<Integer> years = new ArrayList<>();
        while (matcher.find()) years.add(Integer.parseInt(matcher.group(1)));
        if (years.isEmpty()) return null;
        int endYear = years.size() == 1 ? years.get(0) + 1 : years.get(years.size() - 1);
        int yearsToKeep = Math.max(5, retentionYears);
        LocalDate endOfAcademicYear = LocalDate.of(endYear, 8, 31);
        return endOfAcademicYear.plusYears(yearsToKeep).atTime(23, 59, 59).atZone(ZONE).toInstant();
    }

    private void fillActor(EvaluationAuditLog log, boolean system) {
        if (system) {
            log.setActorAccount("system");
            log.setActorName("系统任务");
            log.setActorRole("SYSTEM");
            log.setIpAddress("scheduler");
            log.setTerminal("system");
            return;
        }
        try {
            CurrentUser user = access.current();
            log.setActorUserId(user.id());
            log.setActorAccount(user.account());
            log.setActorName(user.name());
            log.setActorRole(joinRoles(user.authorities()));
            log.setIpAddress(clientIp());
            log.setTerminal(userAgent());
        } catch (RuntimeException ex) {
            // 非 Web 线程或未登录上下文（例如测试/后台线程）按系统任务留痕，不能因此丢失审计记录。
            log.setActorAccount("system");
            log.setActorName("系统任务");
            log.setActorRole("SYSTEM");
            log.setIpAddress("system");
            log.setTerminal("system");
        }
    }

    private static String joinRoles(Set<String> authorities) {
        if (authorities == null || authorities.isEmpty()) return null;
        return String.join(",", new TreeSet<>(authorities));
    }

    /* ==================== 查询 ==================== */

    public record Query(String actor, String operationType, String category, String objectType,
                        Long objectId, Long submissionId, Long periodId, String academicYear,
                        Instant from, Instant to, String keyword, Integer page, Integer size) {}

    public record LogSummary(Long id, String operationType, String operationLabel, String category,
                             String categoryLabel, String objectType, String objectTypeLabel,
                             Long objectId, Long submissionId, Long studentId, Long periodId,
                             String academicYear, Long actorUserId, String actorAccount, String actorName,
                             String actorRole, Instant occurredAt, String ipAddress, String terminal,
                             String changes, String reason, String remark, Instant retainUntil) {}

    public record LogDetail(Long id, String operationType, String operationLabel, String category,
                            String categoryLabel, String objectType, String objectTypeLabel,
                            Long objectId, Long submissionId, Long studentId, Long periodId,
                            String academicYear, Long actorUserId, String actorAccount, String actorName,
                            String actorRole, Instant occurredAt, String ipAddress, String terminal,
                            String beforeSnapshot, String afterSnapshot, String changes, String reason,
                            String remark, Instant retainUntil) {}

    public record PageResult(List<LogSummary> content, long total, int page, int size) {}

    public record YearSummary(String academicYear, long total, Instant firstAt, Instant lastAt,
                              Instant retainUntil, boolean retentionExpired) {}

    public record ArchiveView(List<YearSummary> years, int retentionYears, boolean cleanupAvailable,
                              String note) {}

    public record AccessLogView(Long id, String accessType, String accessTypeLabel, Long actorUserId,
                                String actorAccount, String actorName, String actorRole, Instant occurredAt,
                                String ipAddress, String terminal, String filters, Integer resultCount,
                                String detail) {}

    public record AccessPage(List<AccessLogView> content, long total, int page, int size) {}

    public record OperationMeta(String code, String label, String category, String objectType) {}

    public record EnumMeta(String code, String label) {}

    public record MetaView(List<OperationMeta> operations, List<EnumMeta> categories,
                           List<EnumMeta> objectTypes, int retentionYears) {}

    public record ExportFile(byte[] content, String filename, int rowCount) {}

    public PageResult query(Query request) {
        access.requireAdmin();
        Page<EvaluationAuditLog> page = logs.findAll(specification(request), pageRequest(request));
        recordAccess(AuditOperation.AUDIT_LOG_QUERY, summary(request), page.getNumberOfElements(),
                "第 " + (page.getNumber() + 1) + " 页，共 " + page.getTotalElements() + " 条");
        return new PageResult(page.getContent().stream().map(EvaluationAuditService::summary).toList(),
                page.getTotalElements(), page.getNumber(), page.getSize());
    }

    public LogDetail detail(Long id) {
        access.requireAdmin();
        EvaluationAuditLog log = logs.findById(id).orElseThrow(() -> BizException.notFound("审计日志"));
        recordAccess(AuditOperation.AUDIT_LOG_VIEW, "日志ID=" + id, 1, "查看单条审计日志");
        return detail(log);
    }

    public ArchiveView archives() {
        access.requireAdmin();
        Instant now = Instant.now();
        List<YearSummary> years = logs.summarizeByAcademicYear().stream().map(stat -> new YearSummary(
                stat.getAcademicYear(), stat.getTotal(), stat.getFirstAt(), stat.getLastAt(),
                retainUntil(stat.getAcademicYear()),
                Optional.ofNullable(retainUntil(stat.getAcademicYear())).map(at -> now.isAfter(at)).orElse(false)
        )).toList();
        recordAccess(AuditOperation.AUDIT_LOG_ARCHIVE_SUMMARY, "全部学年", years.size(), "按学年归档统计");
        return new ArchiveView(years, Math.max(5, retentionYears), false,
                "日志按学年归档长期留存，保留期不少于学年结束后 5 年；系统不提供清理入口，期满前不可删除。");
    }

    public ExportFile export(Query request) {
        access.requireAdmin();
        Query normalized = normalize(request);
        int maxRows = Math.max(1, Math.min(exportMaxRows <= 0 ? MAX_EXPORT_ROWS : exportMaxRows, MAX_EXPORT_ROWS));
        List<EvaluationAuditLog> rows = logs.findAll(specification(normalized),
                PageRequest.of(0, maxRows, sort())).getContent();
        byte[] csv = csv(rows);
        recordAccess(AuditOperation.AUDIT_LOG_EXPORT, summary(normalized), rows.size(), "导出审计日志 CSV");
        String filename = "evaluation-audit-log-" + DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
                .withZone(ZONE).format(Instant.now()) + ".csv";
        return new ExportFile(csv, filename, rows.size());
    }

    public AccessPage accessLogs(Integer page, Integer size) {
        access.requireAdmin();
        int p = page == null || page < 0 ? 0 : page;
        int s = size == null ? 20 : Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        Page<EvaluationAuditAccessLog> result = accessLogs.findAllByOrderByOccurredAtDescIdDesc(PageRequest.of(p, s));
        recordAccess(AuditOperation.AUDIT_LOG_ACCESS_QUERY, "第 " + (p + 1) + " 页", result.getNumberOfElements(),
                "查看日志访问留痕");
        return new AccessPage(result.getContent().stream().map(EvaluationAuditService::accessLogView).toList(),
                result.getTotalElements(), result.getNumber(), result.getSize());
    }

    public MetaView meta() {
        access.requireAdmin();
        List<OperationMeta> operations = Arrays.stream(AuditOperation.values())
                .map(op -> new OperationMeta(op.name(), op.getLabel(), op.getCategory().name(), op.getObjectType().name()))
                .toList();
        List<EnumMeta> categories = Arrays.stream(AuditCategory.values())
                .map(c -> new EnumMeta(c.name(), c.getLabel())).toList();
        List<EnumMeta> objectTypes = Arrays.stream(AuditObjectType.values())
                .map(o -> new EnumMeta(o.name(), o.getLabel())).toList();
        return new MetaView(operations, categories, objectTypes, Math.max(5, retentionYears));
    }

    /* ==================== 访问留痕 ==================== */

    private void recordAccess(AuditOperation operation, String filters, int resultCount, String detail) {
        EvaluationAuditAccessLog row = new EvaluationAuditAccessLog();
        row.setAccessType(operation.name());
        row.setOccurredAt(Instant.now().truncatedTo(ChronoUnit.SECONDS));
        row.setFilters(limit(filters, 1000));
        row.setResultCount(resultCount);
        row.setDetail(limit(detail, 1000));
        try {
            CurrentUser user = access.current();
            row.setActorUserId(user.id());
            row.setActorAccount(user.account());
            row.setActorName(user.name());
            row.setActorRole(joinRoles(user.authorities()));
        } catch (RuntimeException ignored) {
            row.setActorAccount("system");
            row.setActorName("系统任务");
            row.setActorRole("SYSTEM");
        }
        row.setIpAddress(clientIp());
        row.setTerminal(userAgent());
        accessLogs.save(row);
    }

    /* ==================== 内部 ==================== */

    private Query normalize(Query request) {
        if (request == null) return new Query(null, null, null, null, null, null, null,
                null, null, null, null, 0, 20);
        String operation = upper(request.operationType());
        if (operation != null) {
            try {
                AuditOperation.valueOf(operation);
            } catch (IllegalArgumentException ex) {
                throw BizException.badRequest("未知的审计操作类型：" + request.operationType());
            }
        }
        String category = upper(request.category());
        if (category != null) {
            try {
                AuditCategory.valueOf(category);
            } catch (IllegalArgumentException ex) {
                throw BizException.badRequest("未知的审计分类：" + request.category());
            }
        }
        String objectType = upper(request.objectType());
        if (objectType != null) {
            try {
                AuditObjectType.valueOf(objectType);
            } catch (IllegalArgumentException ex) {
                throw BizException.badRequest("未知的审计对象类型：" + request.objectType());
            }
        }
        int page = request.page() == null || request.page() < 0 ? 0 : request.page();
        int size = request.size() == null ? 20 : Math.max(1, Math.min(request.size(), MAX_PAGE_SIZE));
        return new Query(strip(request.actor()), operation, category, objectType, request.objectId(),
                request.submissionId(), request.periodId(), strip(request.academicYear()),
                request.from(), request.to(), strip(request.keyword()), page, size);
    }

    private PageRequest pageRequest(Query request) {
        Query q = normalize(request);
        return PageRequest.of(q.page(), q.size(), sort());
    }

    private static Sort sort() {
        return Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.desc("id"));
    }

    private Specification<EvaluationAuditLog> specification(Query request) {
        Query q = normalize(request);
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (q.actor() != null) {
                String like = "%" + q.actor().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("actorAccount")), like),
                        cb.like(cb.lower(root.get("actorName")), like)));
            }
            if (q.operationType() != null) predicates.add(cb.equal(root.get("operationType"), q.operationType()));
            if (q.category() != null) predicates.add(cb.equal(root.get("category"), AuditCategory.valueOf(q.category())));
            if (q.objectType() != null) predicates.add(cb.equal(root.get("objectType"), AuditObjectType.valueOf(q.objectType())));
            if (q.objectId() != null) predicates.add(cb.equal(root.get("objectId"), q.objectId()));
            if (q.submissionId() != null) predicates.add(cb.equal(root.get("submissionId"), q.submissionId()));
            if (q.periodId() != null) predicates.add(cb.equal(root.get("periodId"), q.periodId()));
            if (q.academicYear() != null) predicates.add(cb.equal(root.get("academicYear"), q.academicYear()));
            if (q.from() != null) predicates.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), q.from()));
            if (q.to() != null) predicates.add(cb.lessThanOrEqualTo(root.get("occurredAt"), q.to()));
            if (q.keyword() != null) {
                String like = "%" + q.keyword().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("reason")), like),
                        cb.like(cb.lower(root.get("remark")), like),
                        cb.like(cb.lower(root.get("changes")), like),
                        cb.like(cb.lower(root.get("beforeSnapshot")), like),
                        cb.like(cb.lower(root.get("afterSnapshot")), like),
                        cb.like(cb.lower(root.get("actorAccount")), like),
                        cb.like(cb.lower(root.get("actorName")), like),
                        cb.like(cb.lower(root.get("operationType")), like)));
            }
            return predicates.isEmpty() ? cb.conjunction() : cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static LogSummary summary(EvaluationAuditLog log) {
        AuditOperation op = operation(log.getOperationType());
        AuditObjectType objectType = log.getObjectType();
        AuditCategory category = log.getCategory();
        return new LogSummary(log.getId(), log.getOperationType(), op == null ? log.getOperationType() : op.getLabel(),
                category == null ? null : category.name(), category == null ? null : category.getLabel(),
                objectType == null ? null : objectType.name(), objectType == null ? null : objectType.getLabel(),
                log.getObjectId(), log.getSubmissionId(), log.getStudentId(), log.getPeriodId(),
                log.getAcademicYear(), log.getActorUserId(), log.getActorAccount(), log.getActorName(),
                log.getActorRole(), log.getOccurredAt(), log.getIpAddress(), log.getTerminal(),
                log.getChanges(), log.getReason(), log.getRemark(), log.getRetainUntil());
    }

    private static LogDetail detail(EvaluationAuditLog log) {
        AuditOperation op = operation(log.getOperationType());
        AuditObjectType objectType = log.getObjectType();
        AuditCategory category = log.getCategory();
        return new LogDetail(log.getId(), log.getOperationType(), op == null ? log.getOperationType() : op.getLabel(),
                category == null ? null : category.name(), category == null ? null : category.getLabel(),
                objectType == null ? null : objectType.name(), objectType == null ? null : objectType.getLabel(),
                log.getObjectId(), log.getSubmissionId(), log.getStudentId(), log.getPeriodId(),
                log.getAcademicYear(), log.getActorUserId(), log.getActorAccount(), log.getActorName(),
                log.getActorRole(), log.getOccurredAt(), log.getIpAddress(), log.getTerminal(),
                log.getBeforeSnapshot(), log.getAfterSnapshot(), log.getChanges(), log.getReason(),
                log.getRemark(), log.getRetainUntil());
    }

    private static AccessLogView accessLogView(EvaluationAuditAccessLog log) {
        AuditOperation op = operation(log.getAccessType());
        return new AccessLogView(log.getId(), log.getAccessType(), op == null ? log.getAccessType() : op.getLabel(),
                log.getActorUserId(), log.getActorAccount(), log.getActorName(), log.getActorRole(),
                log.getOccurredAt(), log.getIpAddress(), log.getTerminal(), log.getFilters(),
                log.getResultCount(), log.getDetail());
    }

    private static AuditOperation operation(String code) {
        if (code == null) return null;
        try {
            return AuditOperation.valueOf(code);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private String summary(Query q) {
        if (q == null) return "无筛选条件";
        List<String> parts = new ArrayList<>();
        if (q.actor() != null) parts.add("操作人=" + q.actor());
        if (q.operationType() != null) parts.add("操作类型=" + q.operationType());
        if (q.category() != null) parts.add("分类=" + q.category());
        if (q.objectType() != null) parts.add("对象类型=" + q.objectType());
        if (q.objectId() != null) parts.add("对象ID=" + q.objectId());
        if (q.submissionId() != null) parts.add("申报ID=" + q.submissionId());
        if (q.periodId() != null) parts.add("周期ID=" + q.periodId());
        if (q.academicYear() != null) parts.add("学年=" + q.academicYear());
        if (q.from() != null) parts.add("起=" + TIME.format(q.from()));
        if (q.to() != null) parts.add("止=" + TIME.format(q.to()));
        if (q.keyword() != null) parts.add("关键词=" + q.keyword());
        return parts.isEmpty() ? "无筛选条件" : String.join("；", parts);
    }

    private static byte[] csv(List<EvaluationAuditLog> rows) {
        StringBuilder csv = new StringBuilder("\ufeff");
        csv.append("日志ID,操作时间,操作类型,操作分类,对象类型,对象ID,申报ID,学生ID,周期ID,学年,"
                + "操作人账号,操作人姓名,操作人角色,IP地址,终端,变更字段与前后值,变更前快照,变更后快照,"
                + "原因,备注,保留至\r\n");
        for (EvaluationAuditLog log : rows) {
            AuditOperation op = operation(log.getOperationType());
            Object[] fields = {
                    log.getId(), TIME.format(log.getOccurredAt()),
                    op == null ? log.getOperationType() : op.getLabel(),
                    log.getCategory() == null ? "" : log.getCategory().getLabel(),
                    log.getObjectType() == null ? "" : log.getObjectType().getLabel(),
                    log.getObjectId(), log.getSubmissionId(), log.getStudentId(), log.getPeriodId(),
                    log.getAcademicYear(), log.getActorAccount(), log.getActorName(), log.getActorRole(),
                    log.getIpAddress(), log.getTerminal(), log.getChanges(), log.getBeforeSnapshot(),
                    log.getAfterSnapshot(), log.getReason(), log.getRemark(),
                    log.getRetainUntil() == null ? "" : TIME.format(log.getRetainUntil())
            };
            for (int i = 0; i < fields.length; i++) {
                if (i > 0) csv.append(',');
                csv.append(cell(fields[i]));
            }
            csv.append("\r\n");
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String cell(Object value) {
        String text = value == null ? "" : value.toString();
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) text = "'" + text;
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }

    private static String clientIp() {
        HttpServletRequest request = request();
        if (request == null) return "local";
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String first = forwarded.split(",")[0].strip();
            if (!first.isEmpty()) return limit(first, 64);
        }
        String real = request.getHeader("X-Real-IP");
        if (real != null && !real.isBlank()) return limit(real.strip(), 64);
        return limit(request.getRemoteAddr(), 64);
    }

    private static String userAgent() {
        HttpServletRequest request = request();
        if (request == null) return "local";
        return limit(request.getHeader("User-Agent"), 512);
    }

    private static HttpServletRequest request() {
        var attributes = RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servlet ? servlet.getRequest() : null;
    }

    private static String upper(String value) {
        String text = strip(value);
        return text == null ? null : text.toUpperCase(Locale.ROOT);
    }

    private static String strip(String value) {
        if (value == null) return null;
        String text = value.strip();
        return text.isEmpty() ? null : text;
    }

    private static String limit(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
