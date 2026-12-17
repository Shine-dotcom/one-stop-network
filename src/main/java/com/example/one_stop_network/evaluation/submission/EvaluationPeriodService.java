package com.example.one_stop_network.evaluation.submission;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.*;
import com.example.one_stop_network.evaluation.domain.*;
import com.example.one_stop_network.evaluation.repository.*;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.security.CurrentUser;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 申报周期管理：手动/预约开启、关闭、延期、归档、临期提醒与审计。
 *
 * 状态机：NOT_OPENED --到点/手动--> OPEN --到点/手动/归档--> CLOSED。
 * 已关闭周期不可重新开启，需要新建周期；手动操作全部落审计日志。
 */
@Service
@Transactional
public class EvaluationPeriodService {
    private static final DateTimeFormatter DEADLINE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Asia/Shanghai"));
    private static final String KIND_CLOSING = "PERIOD_CLOSING";

    private final EvaluationPeriodRepository periods;
    private final EvaluationStudentRepository students;
    private final EvaluationSubmissionRepository submissions;
    private final EvaluationAuditRepository audits;
    private final EvaluationNotificationRepository notifications;
    private final EvaluationAccess access;
    private final EvaluationAuditService auditLog;
    private final ApplicationEventPublisher events;

    public EvaluationPeriodService(EvaluationPeriodRepository periods, EvaluationStudentRepository students,
            EvaluationSubmissionRepository submissions, EvaluationAuditRepository audits,
            EvaluationNotificationRepository notifications, EvaluationAccess access,
            EvaluationAuditService auditLog, ApplicationEventPublisher events) {
        this.periods = periods;
        this.students = students;
        this.submissions = submissions;
        this.audits = audits;
        this.notifications = notifications;
        this.access = access;
        this.auditLog = auditLog;
        this.events = events;
    }

    public record PeriodInput(String academicYear, String className, Instant openAt, Instant closeAt,
                              Integer reminderHours, Boolean openNow, String term, String changeReason) {
        public PeriodInput(String academicYear, String className, Instant openAt, Instant closeAt,
                           Integer reminderHours, Boolean openNow) {
            this(academicYear, className, openAt, closeAt, reminderHours, openNow, null, null);
        }
        public PeriodInput(String academicYear, String className, Instant openAt, Instant closeAt,
                           Integer reminderHours, Boolean openNow, String term) {
            this(academicYear, className, openAt, closeAt, reminderHours, openNow, term, null);
        }
    }
    public record SchoolWideInput(String academicYear, List<String> classNames, Instant openAt, Instant closeAt,
                                  Integer reminderHours, Boolean openNow, String term) {
        public SchoolWideInput(String academicYear, List<String> classNames, Instant openAt, Instant closeAt,
                               Integer reminderHours, Boolean openNow) {
            this(academicYear, classNames, openAt, closeAt, reminderHours, openNow, null);
        }
    }

    /* ---------------- 查询 ---------------- */

    @Transactional(readOnly = true)
    public List<EvaluationPeriod> listPeriods() {
        if (access.periodAdmin() || access.reviewer()) {
            // 班主任只看到自己绑定班级的周期；其它角色 canAccessClass 恒为 true。
            return periods.findAll().stream()
                    .filter(p -> access.canAccessClass(p.getClassName()))
                    .toList();
        }
        var student = students.findByUserId(access.current().id())
                .orElseThrow(() -> BizException.notFound("学生资料"));
        return periods.findAll().stream()
                .filter(p -> p.getClassName().equals(student.getClassName()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<EvaluationAudit> auditTrail(Long id) {
        access.requirePeriodAdmin();
        if (!periods.existsById(id)) throw BizException.notFound("周期");
        requirePeriodScope(periods.findById(id).orElseThrow(() -> BizException.notFound("周期")));
        return audits.findByPeriodIdOrderByCreatedAtAsc(id);
    }

    /** 全校统一创建时可选的在册班级（来自学生档案，去重排序）；班主任只返回绑定班级。 */
    @Transactional(readOnly = true)
    public List<String> listClasses() {
        access.requirePeriodAdmin();
        List<String> all = students.findAll().stream()
                .map(EvaluationStudent::getClassName)
                .filter(java.util.Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .sorted()
                .toList();
        return access.visibleClasses(all);
    }

    /**
     * 全校统一：为所选班级各生成一个周期，共用同一套时间与提醒设置。
     * 任一班级冲突则整批回滚，避免只创建了一半。
     */
    public List<EvaluationPeriod> createSchoolWide(SchoolWideInput in) {
        access.requirePeriodAdmin();
        require(in != null, "缺少周期参数");
        require(in.classNames() != null && !in.classNames().isEmpty(), "请至少选择一个班级");
        return in.classNames().stream().filter(java.util.Objects::nonNull).map(String::trim)
                .filter(s -> !s.isEmpty()).distinct()
                .map(className -> savePeriod(null, new PeriodInput(in.academicYear(), className,
                        in.openAt(), in.closeAt(), in.reminderHours(), in.openNow(), in.term())))
                .toList();
    }

    /* ---------------- 创建 / 编辑 / 归档 ---------------- */

    public EvaluationPeriod savePeriod(Long id, PeriodInput in) {
        access.requirePeriodAdmin();
        require(in != null, "缺少周期参数");
        String year = text(in.academicYear(), 32, "学年");
        String className = text(in.className(), 128, "班级");
        String term = term(in.term());
        access.requireClassAccess(className);
        Instant closeAt = in.closeAt();
        require(closeAt != null, "关闭时间必填");
        require(closeAt.isAfter(Instant.now()), "关闭时间必须晚于当前时间");
        Instant openAt = in.openAt();
        if (openAt != null) require(openAt.isBefore(closeAt), "开放时间必须早于关闭时间");
        Integer reminderHours = validateReminderHours(in.reminderHours());

        EvaluationPeriod p = id == null ? new EvaluationPeriod() : lockedPeriod(id);
        require(!p.isArchived(), "归档周期禁止修改");
        var beforeSnapshot = id == null ? null : AuditSnapshots.period(p);
        if (id != null) {
            require(java.util.Objects.equals(p.getAcademicYear(), year)
                    && java.util.Objects.equals(p.getClassName(), className), "周期学年和班级不可更改");
        } else {
            require(periods.countByAcademicYearAndClassName(year, className) == 0,
                    "该学年班级的申报周期已经存在（含归档）");
        }

        PeriodStatus before = p.getStatus();
        String beforeDetail = id == null ? "尚未创建" : describe(p);
        if (id == null) {
            p.setAcademicYear(year);
            p.setClassName(className);
            p.setTerm(term);
            p.setStatus(PeriodStatus.NOT_OPENED);
        } else if (before == PeriodStatus.CLOSED) {
            throw BizException.badRequest("已关闭周期不可修改，请新建周期");
        } else if (before == PeriodStatus.OPEN) {
            // 开放中只能改截止时间与提醒；预约开放时间以实际开放记录为准，忽略前端回传值。
            openAt = p.getOpenAt();
        }
        if (openAt != null) require(openAt.isBefore(closeAt), "开放时间必须早于关闭时间");
        p.setTerm(term);
        p.setOpenAt(openAt);
        p.setCloseAt(closeAt);
        p.setReminderHours(reminderHours);
        periods.save(p);
        writeAudit(null, p.getId(), id == null ? "PERIOD_CREATED" : "PERIOD_UPDATED",
                (id == null ? "新建周期 " : "编辑周期 ") + beforeDetail + " -> " + describe(p));
        writeStructured(id == null ? AuditOperation.CREATE_PERIOD : AuditOperation.UPDATE_PERIOD, p, beforeSnapshot,
                in.changeReason() == null || in.changeReason().isBlank()
                        ? (id == null ? "新建申报周期" : "管理员修改周期设置") : in.changeReason(),
                (id == null ? "新建周期 " : "编辑周期 ") + beforeDetail + " -> " + describe(p), false);

        if (id == null && Boolean.TRUE.equals(in.openNow())) {
            manualOpen(p, "创建后立即开启");
        }
        return p;
    }

    /** 手动开启：立即对周期所辖学生开放，可早于预约开启时间。 */
    public EvaluationPeriod open(Long id) {
        access.requirePeriodAdmin();
        EvaluationPeriod p = lockedPeriod(id);
        requirePeriodScope(p);
        if (p.getStatus() == PeriodStatus.OPEN) return p;
        return manualOpen(p, "手动开启");
    }

    /** 手动关闭：立即停止学生侧写操作，未提交内容作为草稿保留。 */
    public EvaluationPeriod close(Long id) {
        access.requirePeriodAdmin();
        EvaluationPeriod p = lockedPeriod(id);
        requirePeriodScope(p);
        require(!p.isArchived(), "归档周期不可修改");
        if (p.getStatus() == PeriodStatus.CLOSED) return p;
        String beforeDetail = describe(p);
        var beforeSnapshot = AuditSnapshots.period(p);
        p.setStatus(PeriodStatus.CLOSED);
        p.setClosedAt(Instant.now());
        periods.save(p);
        writeAudit(null, id, "PERIOD_CLOSED", "手动关闭 " + beforeDetail + " -> " + describe(p));
        writeStructured(AuditOperation.UPDATE_PERIOD, p, beforeSnapshot, "管理员手动关闭申报周期",
                "手动关闭 " + beforeDetail + " -> " + describe(p), false);
        // 无论关闭前是未开启还是申报中，关闭后都触发一次全量计算（未开启即关闭时按现有数据出分）。
        publishClosed(p);
        return p;
    }

    /** 延长截止时间：仅开放中或尚未开启的周期可延期。 */
    public EvaluationPeriod extend(Long id, Instant closeAt) {
        access.requirePeriodAdmin();
        require(closeAt != null, "新的关闭时间必填");
        require(closeAt.isAfter(Instant.now()), "新的关闭时间必须晚于当前时间");
        EvaluationPeriod p = lockedPeriod(id);
        requirePeriodScope(p);
        require(!p.isArchived(), "归档周期不可修改");
        require(p.getStatus() != PeriodStatus.CLOSED, "已关闭周期不可延长");
        if (p.getOpenAt() != null) require(closeAt.isAfter(p.getOpenAt()), "关闭时间必须晚于开放时间");
        Instant oldClose = p.getCloseAt();
        var beforeSnapshot = AuditSnapshots.period(p);
        p.setCloseAt(closeAt);
        periods.save(p);
        writeAudit(null, id, "PERIOD_EXTENDED",
                "延长截止时间 " + (oldClose == null ? "—" : DEADLINE_FORMAT.format(oldClose))
                        + " -> " + DEADLINE_FORMAT.format(closeAt));
        writeStructured(AuditOperation.UPDATE_PERIOD, p, beforeSnapshot, "管理员延长申报截止时间",
                "截止时间 " + (oldClose == null ? "—" : DEADLINE_FORMAT.format(oldClose))
                        + " -> " + DEADLINE_FORMAT.format(closeAt), false);
        return p;
    }

    /** 取消预约开启：仅未开启周期可取消，之后只能手动开启。 */
    public EvaluationPeriod cancelScheduledOpen(Long id) {
        access.requirePeriodAdmin();
        EvaluationPeriod p = lockedPeriod(id);
        requirePeriodScope(p);
        require(!p.isArchived(), "归档周期不可修改");
        require(p.getStatus() == PeriodStatus.NOT_OPENED, "仅未开启周期可取消预约开启");
        require(p.getOpenAt() != null, "当前没有预约开启任务");
        Instant oldOpen = p.getOpenAt();
        var beforeSnapshot = AuditSnapshots.period(p);
        p.setOpenAt(null);
        periods.save(p);
        writeAudit(null, id, "PERIOD_SCHEDULE_CANCELLED",
                "取消预约开启，原定 " + DEADLINE_FORMAT.format(oldOpen));
        writeStructured(AuditOperation.UPDATE_PERIOD, p, beforeSnapshot, "管理员取消预约开启",
                "原定开启时间 " + DEADLINE_FORMAT.format(oldOpen), false);
        return p;
    }

    public EvaluationPeriod archive(Long id) {
        access.requirePeriodAdmin();
        EvaluationPeriod p = lockedPeriod(id);
        requirePeriodScope(p);
        require(!p.isArchived(), "周期已归档");
        PeriodStatus before = p.getStatus();
        var beforeSnapshot = AuditSnapshots.period(p);
        p.setArchived(true);
        if (p.getStatus() != PeriodStatus.CLOSED) {
            p.setStatus(PeriodStatus.CLOSED);
            p.setClosedAt(Instant.now());
        }
        periods.save(p);
        writeAudit(null, id, "PERIOD_ARCHIVED", "周期归档 " + before + " -> CLOSED");
        writeStructured(AuditOperation.UPDATE_PERIOD, p, beforeSnapshot, "管理员归档申报周期",
                "周期归档 " + before + " -> CLOSED", false);
        if (before == PeriodStatus.OPEN) publishClosed(p);
        else events.publishEvent(new EvaluationChangedEvent(id, null, EvaluationChangedEvent.Kind.PERIOD_ARCHIVED));
        return p;
    }

    /**
     * 取消归档：归档只是封存，不是删除。取消后恢复为“已关闭”状态，
     * 该学年班级重新出现在计算任务的可选范围里（成绩重算仍受关闭周期规则约束）。
     */
    public EvaluationPeriod unarchive(Long id) {
        access.requirePeriodAdmin();
        EvaluationPeriod p = lockedPeriod(id);
        requirePeriodScope(p);
        require(p.isArchived(), "周期未归档，无需取消归档");
        var beforeSnapshot = AuditSnapshots.period(p);
        p.setArchived(false);
        p.setStatus(PeriodStatus.CLOSED);
        periods.save(p);
        writeAudit(null, id, "PERIOD_UNARCHIVED", "取消归档，恢复为 CLOSED");
        writeStructured(AuditOperation.UPDATE_PERIOD, p, beforeSnapshot, "管理员取消周期归档",
                "取消归档，恢复为 CLOSED", false);
        return p;
    }

    /* ---------------- 定时任务 ---------------- */

    /**
     * 一次扫描：自动开启、临期提醒、自动关闭。由 {@link EvaluationPeriodScheduler} 周期调用。
     */
    public void scheduledTick() {
        Instant now = Instant.now();
        autoOpen(now);
        sendClosingReminders(now);
        autoClose(now);
    }

    private void autoOpen(Instant now) {
        for (EvaluationPeriod candidate : periods.findByStatusAndArchivedFalseAndOpenAtLessThanEqual(PeriodStatus.NOT_OPENED, now)) {
            EvaluationPeriod p = periods.lockById(candidate.getId()).orElse(null);
            if (p == null || p.isArchived() || p.getStatus() != PeriodStatus.NOT_OPENED
                    || p.getOpenAt() == null || p.getOpenAt().isAfter(now)) continue;
            if (p.getCloseAt() != null && !now.isBefore(p.getCloseAt())) {
                // 应用停机跨过整个申报窗口：直接落为已关闭，关闭后同样自动开始全量计算。
                var beforeSnapshot = AuditSnapshots.period(p);
                p.setStatus(PeriodStatus.CLOSED);
                p.setClosedAt(now);
                periods.save(p);
                writeAudit(null, p.getId(), "PERIOD_AUTO_CLOSED", "应用恢复时已错过申报窗口 " + describe(p));
                writeStructured(AuditOperation.UPDATE_PERIOD, p, beforeSnapshot,
                        "应用恢复时已错过申报窗口，系统自动关闭", describe(p), true);
                publishClosed(p);
                continue;
            }
            var beforeSnapshot = AuditSnapshots.period(p);
            p.setStatus(PeriodStatus.OPEN);
            p.setOpenedAt(now);
            p.setClosedAt(null);
            periods.save(p);
            writeAudit(null, p.getId(), "PERIOD_AUTO_OPENED", "预约到点自动开启 " + describe(p));
            writeStructured(AuditOperation.UPDATE_PERIOD, p, beforeSnapshot,
                    "预约到点，系统自动开启申报周期", describe(p), true);
        }
    }

    private void autoClose(Instant now) {
        for (EvaluationPeriod candidate : periods.findByStatusAndArchivedFalseAndCloseAtLessThanEqual(PeriodStatus.OPEN, now)) {
            EvaluationPeriod p = periods.lockById(candidate.getId()).orElse(null);
            if (p == null || p.isArchived() || p.getStatus() != PeriodStatus.OPEN
                    || p.getCloseAt() == null || p.getCloseAt().isAfter(now)) continue;
            var beforeSnapshot = AuditSnapshots.period(p);
            p.setStatus(PeriodStatus.CLOSED);
            p.setClosedAt(now);
            periods.save(p);
            writeAudit(null, p.getId(), "PERIOD_AUTO_CLOSED", "预约到点自动关闭 " + describe(p));
            writeStructured(AuditOperation.UPDATE_PERIOD, p, beforeSnapshot,
                    "预约到点，系统自动关闭申报周期", describe(p), true);
            publishClosed(p);
        }
    }

    private void sendClosingReminders(Instant now) {
        for (EvaluationPeriod p : periods.findByArchivedFalseAndReminderHoursIsNotNullAndReminderSentAtIsNull()) {
            if (p.getStatus() != PeriodStatus.OPEN || p.getCloseAt() == null || p.getReminderHours() == null
                    || p.getReminderSentAt() != null) continue;
            Instant threshold = p.getCloseAt().minus(Duration.ofHours(p.getReminderHours()));
            if (now.isBefore(threshold) || !now.isBefore(p.getCloseAt())) continue;

            int sent = 0;
            String content = "你的「" + p.getAcademicYear() + " · " + p.getClassName() + "」综测申报将于 "
                    + DEADLINE_FORMAT.format(p.getCloseAt()) + " 截止，请及时提交或补充材料。";
            for (EvaluationStudent s : students.findByClassName(p.getClassName())) {
                if (!submissions.findActiveByPeriodIdAndStudentId(p.getId(), s.getId()).isEmpty()) continue;
                if (!notifications.existsByPeriodIdAndUserIdAndKind(p.getId(), s.getUserId(), KIND_CLOSING)) {
                    EvaluationNotification n = new EvaluationNotification();
                    n.setPeriodId(p.getId());
                    n.setUserId(s.getUserId());
                    n.setKind(KIND_CLOSING);
                    n.setTitle("综测申报即将截止");
                    n.setContent(content);
                    n.setCreatedAt(now);
                    notifications.save(n);
                }
                sent++;
            }
            var beforeSnapshot = AuditSnapshots.period(p);
            p.setReminderSentAt(now);
            periods.save(p);
            writeAudit(null, p.getId(), "PERIOD_REMINDER_SENT",
                    "截止前" + p.getReminderHours() + "小时提醒，覆盖未提交学生 " + sent + " 人");
            writeStructured(AuditOperation.UPDATE_PERIOD, p, beforeSnapshot,
                    "系统发送临期提醒，覆盖未提交学生 " + sent + " 人", "提醒时间已记录", true);
        }
    }

    /* ---------------- 站内通知 ---------------- */

    @Transactional(readOnly = true)
    public List<EvaluationNotification> myNotifications() {
        return notifications.findByUserIdOrderByCreatedAtDesc(access.current().id());
    }

    @Transactional(readOnly = true)
    public long unreadNotificationCount() {
        return notifications.countByUserIdAndReadAtIsNull(access.current().id());
    }

    public EvaluationNotification markNotificationRead(Long id) {
        var n = notifications.findByIdAndUserId(id, access.current().id())
                .orElseThrow(() -> BizException.notFound("通知"));
        if (n.getReadAt() == null) {
            n.setReadAt(Instant.now());
            notifications.save(n);
        }
        return n;
    }

    public void markAllNotificationsRead() {
        for (var n : notifications.findByUserIdAndReadAtIsNullOrderByCreatedAtDesc(access.current().id())) {
            n.setReadAt(Instant.now());
            notifications.save(n);
        }
    }

    /* ---------------- 内部 ---------------- */

    private EvaluationPeriod manualOpen(EvaluationPeriod p, String source) {
        require(!p.isArchived(), "归档周期不可修改");
        require(p.getStatus() != PeriodStatus.OPEN, "申报通道已开启");
        require(p.getStatus() != PeriodStatus.CLOSED, "已关闭周期不可重新开启，请新建周期");
        Instant now = Instant.now();
        require(p.getCloseAt() != null && now.isBefore(p.getCloseAt()), "关闭时间已过，请先延长截止时间");
        String beforeDetail = describe(p);
        var beforeSnapshot = AuditSnapshots.period(p);
        p.setStatus(PeriodStatus.OPEN);
        p.setOpenedAt(now);
        p.setClosedAt(null);
        // 手动提前开启时同步实际开放时间，便于学生端和审计准确展示。
        if (p.getOpenAt() == null || now.isBefore(p.getOpenAt())) p.setOpenAt(now);
        periods.save(p);
        writeAudit(null, p.getId(), "PERIOD_MANUALLY_OPENED", source + " " + beforeDetail + " -> " + describe(p));
        writeStructured(AuditOperation.UPDATE_PERIOD, p, beforeSnapshot, source + "申报周期",
                beforeDetail + " -> " + describe(p), false);
        return p;
    }

    private void publishClosed(EvaluationPeriod p) {
        events.publishEvent(new EvaluationChangedEvent(p.getId(), null, EvaluationChangedEvent.Kind.PERIOD_CLOSED));
    }

    private void writeStructured(AuditOperation operation, EvaluationPeriod p,
                                 java.util.Map<String, String> before, String reason, String remark,
                                 boolean system) {
        var after = AuditSnapshots.period(p);
        var entry = AuditEntry.of(operation)
                .object(AuditObjectType.PERIOD, p.getId())
                .period(p.getId())
                .academicYear(p.getAcademicYear())
                .before(AuditSnapshots.json(before))
                .after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason(reason)
                .remark(remark);
        if (system) entry.system();
        auditLog.record(entry);
    }

    private void writeAudit(Long actorId, Long periodId, String action, String detail) {
        EvaluationAudit a = new EvaluationAudit();
        if (actorId != null) {
            a.setActorUserId(actorId);
        } else if (access != null) {
            try {
                CurrentUser u = access.current();
                a.setActorUserId(u.id());
                a.setActorAccount(u.account());
                a.setActorName(u.name());
            } catch (RuntimeException ignored) {
                // 定时任务没有登录上下文，保留系统操作人。
                a.setActorName("系统任务");
            }
        }
        a.setPeriodId(periodId);
        a.setAction(action);
        a.setDetail(optional(detail, 4000, "审计详情"));
        a.setCreatedAt(Instant.now());
        audits.save(a);
    }

    private static String describe(EvaluationPeriod p) {
        return "status=" + p.getStatus()
                + ", term=" + p.getTerm()
                + ", openAt=" + (p.getOpenAt() == null ? "—" : DEADLINE_FORMAT.format(p.getOpenAt()))
                + ", closeAt=" + (p.getCloseAt() == null ? "—" : DEADLINE_FORMAT.format(p.getCloseAt()))
                + ", reminder=" + (p.getReminderHours() == null ? "关闭" : p.getReminderHours() + "h")
                + ", archived=" + p.isArchived();
    }

    private static Integer validateReminderHours(Integer hours) {
        if (hours == null) return null;
        require(hours >= 1 && hours <= 168, "临期提醒需在截止前1至168小时");
        return hours;
    }

    private EvaluationPeriod lockedPeriod(Long id) {
        return periods.lockById(id).orElseThrow(() -> BizException.notFound("周期"));
    }

    /** 班主任只能操作绑定班级的周期。 */
    private void requirePeriodScope(EvaluationPeriod p) {
        access.requireClassAccess(p.getClassName());
    }

    private static String text(String value, int max, String name) {
        require(value != null && !value.isBlank(), name + "不能为空");
        return optional(value.trim(), max, name);
    }

    /** 学期为空时按“全学年”归档，保证水印始终有学年/学期口径。 */
    private static String term(String value) {
        if (value == null || value.isBlank()) return "全学年";
        String normalized = value.trim();
        require(normalized.length() <= 16, "学期超出长度限制");
        return normalized;
    }

    private static String optional(String value, int max, String name) {
        require(value == null || value.length() <= max, name + "超出长度限制");
        return value;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw BizException.badRequest(message);
    }
}
