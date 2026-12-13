package com.example.one_stop_network.evaluation.submission;

import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.*;
import com.example.one_stop_network.evaluation.domain.*;
import com.example.one_stop_network.evaluation.material.EvaluationMaterial;
import com.example.one_stop_network.evaluation.material.EvaluationMaterialRepository;
import com.example.one_stop_network.evaluation.material.MaterialStatus;
import com.example.one_stop_network.evaluation.repository.*;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
public class EvaluationSubmissionService {
    private static final String DUPLICATE_REASON_PREFIX = "重复申报，不予计分";
    /** 审核环节允许写入的结果状态。待审核/审核中由提交与开始审核动作产生。 */
    private static final Set<ReviewStatus> REVIEW_RESULTS = EnumSet.of(
            ReviewStatus.APPROVED, ReviewStatus.REJECTED, ReviewStatus.RETURNED,
            ReviewStatus.DUPLICATE, ReviewStatus.INVALID);

    private final EvaluationStudentRepository students;
    private final EvaluationPeriodRepository periods;
    private final EvaluationSubmissionRepository submissions;
    private final EvaluationAuditRepository audits;
    private final EvaluationSubmissionTransitionRepository transitionLogs;
    private final EvaluationMaterialRepository materials;
    private final UserRepository users;
    private final EvaluationAccess access;
    private final EvaluationAuditService auditLog;
    private final ApplicationEventPublisher events;
    /** 批量条目逐条独立事务：单条失败不回滚已成功的条目。 */
    private final TransactionTemplate batchItemTransaction;

    public EvaluationSubmissionService(EvaluationStudentRepository students, EvaluationPeriodRepository periods,
            EvaluationSubmissionRepository submissions, EvaluationAuditRepository audits,
            EvaluationSubmissionTransitionRepository transitionLogs, EvaluationMaterialRepository materials,
            UserRepository users, EvaluationAccess access, EvaluationAuditService auditLog,
            ApplicationEventPublisher events, PlatformTransactionManager transactionManager) {
        this.students=students; this.periods=periods; this.submissions=submissions; this.audits=audits;
        this.transitionLogs=transitionLogs; this.materials=materials; this.users=users; this.access=access;
        this.auditLog=auditLog; this.events=events;
        this.batchItemTransaction = new TransactionTemplate(transactionManager);
        this.batchItemTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    public record StudentInput(Long userId, String studentNumber, String className, boolean graduatedFrozen,
                               String changeReason) {
        public StudentInput(Long userId, String studentNumber, String className, boolean graduatedFrozen) {
            this(userId, studentNumber, className, graduatedFrozen, null);
        }
    }
    public record SubmissionInput(Long studentId, Long periodId, EvaluationCategory category, String title,
                                  String description, String changeReason) {
        public SubmissionInput(Long studentId, Long periodId, EvaluationCategory category, String title,
                               String description) {
            this(studentId, periodId, category, title, description, null);
        }
    }
    /**
     * 审核请求。
     * rejectionReasonCodes 为预设常见原因编码；rejectionReason 为补充说明/驳回理由；
     * remark 为审核备注，一并写入流转日志。
     */
    public record ReviewInput(ReviewStatus status, BigDecimal approvedScore, String rejectionReason,
                              Long duplicateOfId, List<String> rejectionReasonCodes, String remark) {
        /** 兼容既有调用方：不指定保留条目与预设原因。 */
        public ReviewInput(ReviewStatus status, BigDecimal approvedScore, String rejectionReason) {
            this(status, approvedScore, rejectionReason, null, null, null);
        }
        /** 兼容既有调用方：不指定预设原因与备注。 */
        public ReviewInput(ReviewStatus status, BigDecimal approvedScore, String rejectionReason, Long duplicateOfId) {
            this(status, approvedScore, rejectionReason, duplicateOfId, null, null);
        }
    }
    public record BatchReviewInput(List<Long> ids, ReviewInput review) {}
    /** 单条失败明细：失败条目保持原状，前端可据此单独重试。 */
    public record BatchReviewFailure(Long id, String title, String reason) {}
    /** 批量审核非原子结果：成功条数、失败条数与失败明细。 */
    public record BatchReviewResult(int total, int successCount, int failureCount,
                                    List<Long> successIds, List<BatchReviewFailure> failures) {}
    public record DuplicateCandidate(Long id, String title, EvaluationCategory category, ReviewStatus status,
                                     Instant updatedAt, String matchedOn) {}
    public record DuplicateHint(boolean duplicate, String message, List<DuplicateCandidate> candidates) {}
    public record RejectionReasonOption(String code, String label, String hint) {
        static RejectionReasonOption of(RejectionReason reason) {
            return new RejectionReasonOption(reason.name(), reason.getLabel(), reason.getHint());
        }
    }

    public EvaluationStudent saveStudent(Long id, StudentInput in) {
        access.requireAdmin(); require(in != null && in.userId()!=null, "必须指定现有用户");
        require(users.existsById(in.userId()), "关联用户不存在");
        EvaluationStudent s = id == null ? new EvaluationStudent() : student(id);
        var before = id == null ? null : AuditSnapshots.student(s);
        if (id != null) {
            require(!s.isGraduatedFrozen(), "毕业冻结学生不可修改");
            require(s.getUserId().equals(in.userId()), "学生关联用户不可更换");
            // 冻结/解冻必须走专用操作并填写原因，避免通过编辑档案绕过审计与通知。
            require(s.isGraduatedFrozen() == in.graduatedFrozen(), "冻结状态请通过冻结/解冻操作变更并填写原因");
            if (!Objects.equals(s.getClassName(), in.className())) {
                require(submissions.countActiveByStudentId(id) == 0, "已有申报的学生不可更换班级");
            }
        }
        String number=text(in.studentNumber(),64,"学号");
        require(students.findAll().stream().noneMatch(other->!Objects.equals(other.getId(),id) && (other.getUserId().equals(in.userId()) || other.getStudentNumber().equals(number))),"用户或学号已经关联学生");
        s.setUserId(in.userId()); s.setStudentNumber(number);
        s.setClassName(text(in.className(),128,"班级"));
        if (id == null) {
            s.setGraduatedFrozen(in.graduatedFrozen());
            if (in.graduatedFrozen()) {
                s.setFrozenAt(Instant.now());
                s.setFrozenReason("新建学生档案时标记毕业冻结");
            }
        }
        students.save(s);
        var after = AuditSnapshots.student(s);
        auditLog.record(AuditEntry.of(id == null ? AuditOperation.CREATE_STUDENT : AuditOperation.UPDATE_STUDENT)
                .object(AuditObjectType.STUDENT, s.getId()).student(s.getId())
                .before(AuditSnapshots.json(before)).after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason(id == null ? "新增学生档案" : defaultReason(in.changeReason(), "管理员修改学生档案"))
                .remark("学生资料保存"));
        log(null,s.getId(),null,"STUDENT_SAVED","学生资料保存");
        if (s.isGraduatedFrozen()) periods.findAll().stream().filter(p->p.getClassName().equals(s.getClassName()) && !p.isArchived())
                .forEach(p->{
                    log(null,s.getId(),p.getId(),"STUDENT_FROZEN","账号已冻结（新建档案时标记）；原因="+s.getFrozenReason()+"；排除后续计算，在途申报继续审核");
                    events.publishEvent(new EvaluationChangedEvent(p.getId(),s.getId(),EvaluationChangedEvent.Kind.STUDENT_CHANGED));
                });
        return s;
    }
    @Transactional(readOnly=true)
    public List<EvaluationStudent> listStudents() {
        if (access.reviewer()) return students.findAll();
        return students.findByUserId(access.current().id()).map(List::of).orElseGet(List::of);
    }

    /** 驳回/退回/无效可选的预设常见原因，前端据此渲染快捷选项。 */
    @Transactional(readOnly=true)
    public List<RejectionReasonOption> rejectionReasons() {
        access.current();
        return Arrays.stream(RejectionReason.values()).map(RejectionReasonOption::of).toList();
    }

    /**
     * 学生提交前的重复申报软提醒：不拦截、不改变任何状态，只返回同学生、同周期下
     * 同类别或同标题的已有申报，供学生自行确认。是否构成重复申报由人工审核判定。
     */
    @Transactional(readOnly=true)
    public DuplicateHint duplicateHint(Long studentId, Long periodId, EvaluationCategory category, String title, Long excludeId) {
        require(studentId != null && periodId != null && category != null, "学生、周期和类别必填");
        var s = student(studentId);
        access.requireReadable(s.getUserId());
        var p = period(periodId);
        require(p.getClassName().equals(s.getClassName()), "学生班级与周期不匹配");
        return buildHint(studentId, periodId, category, title, excludeId);
    }

    public EvaluationSubmission saveSubmission(Long id, SubmissionInput in) {
        require(in!=null && in.studentId()!=null && in.periodId()!=null && in.category()!=null,"学生、周期和类别必填");
        var s=student(in.studentId());
        // 服务端二次校验账号状态：即使绕过前端直接调用提交接口，冻结账号也不会写入申报记录。
        if (s.isGraduatedFrozen()) throw BizException.forbidden("账号已冻结，无法申报");
        // 审核教师可以代录（线下材料补录），但审计里必须留下真实操作人，不能再统一写成“学生提交”
        boolean owner = access.current().id() != null && access.current().id().equals(s.getUserId());
        if(id==null || !access.reviewer()) access.requireOwnerOrAdmin(s.getUserId());
        var p=lockedPeriod(in.periodId()); writable(p,s,true);
        EvaluationSubmission row;
        ReviewStatus from;
        LinkedHashMap<String, String> before = null;
        if (id == null) { row = new EvaluationSubmission(); row.setCreatedAt(Instant.now()); from = null; }
        else {
            row = requireWritableSubmission(id); from = row.getStatus();
            before = AuditSnapshots.submission(row);
            require(row.getStudentId().equals(in.studentId()) && row.getPeriodId().equals(in.periodId()),"申报归属不可更改");
        }
        row.setStudentId(s.getId()); row.setPeriodId(p.getId()); row.setCategory(in.category());
        row.setTitle(text(in.title(),255,"标题")); row.setDescription(optional(in.description(),4000,"说明"));
        resetReview(row); submissions.save(row);
        var after = AuditSnapshots.submission(row);
        auditLog.record(AuditEntry.of(id == null ? AuditOperation.SUBMIT_SUBMISSION : AuditOperation.UPDATE_SUBMISSION)
                .object(AuditObjectType.SUBMISSION, row.getId()).submission(row.getId())
                .student(row.getStudentId()).period(row.getPeriodId())
                .before(AuditSnapshots.json(before)).after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason(id == null
                        ? (owner ? "学生提交申报" : "教师代录申报（操作人：" + actorName() + "）")
                        : defaultReason(in.changeReason(), owner
                                ? "修改申报内容并重新提交，审核重置为待审核"
                                : "教师代改申报并重新提交，审核重置为待审核（操作人：" + actorName() + "）"))
                .remark(id == null ? null : "原状态=" + (from == null ? "—" : from.name())));
        log(row.getId(),row.getStudentId(),row.getPeriodId(),"SAVED","最后保存覆盖原内容，审核重置");
        // 重新提交不覆盖原驳回记录：旧状态、驳回理由保留在上一条流转中，新流转从当前状态继续。
        recordTransition(row, from, ReviewStatus.PENDING,
                id == null ? SubmissionTransitionAction.SUBMIT : SubmissionTransitionAction.RESUBMIT,
                null, null, id == null
                        ? (owner ? "学生首次提交申报" : "教师代录，首次提交申报（操作人：" + actorName() + "）")
                        : "学生修改后重新提交" + (from == null ? "" : "（原状态：" + from.getLabel() + "）"));
        // 重复申报不做硬拦截；学生确认软提醒后继续提交时，把风险记录进审计供后续人工甄别。
        if (id == null) {
            DuplicateHint hint = buildHint(row.getStudentId(), row.getPeriodId(), row.getCategory(), row.getTitle(), row.getId());
            if (hint.duplicate()) {
                log(row.getId(),row.getStudentId(),row.getPeriodId(),"DUPLICATE_RISK_ACKNOWLEDGED",
                        "软提醒后仍提交：" + hint.message() + "；候选=" + candidateSummary(hint));
            }
        }
        changed(row); return withReviewerName(row);
    }

    @Transactional(readOnly=true)
    public List<EvaluationSubmission> listSubmissions(Long periodId) {
        EvaluationPeriod p = period(periodId);
        // 班主任只能看自己绑定班级的周期；校领导只保留被推送给校领导的申报。
        access.requireClassAccess(p.getClassName());
        List<EvaluationSubmission> rows;
        if(access.reviewer()) rows = submissions.findActiveByPeriodId(periodId);
        else {
            var s=students.findByUserId(access.current().id()).orElseThrow(()->BizException.notFound("学生资料"));
            rows = submissions.findActiveByPeriodIdAndStudentId(periodId,s.getId());
        }
        if (access.reviewer() && access.seesOnlyPushedSubmissions()) {
            rows = rows.stream()
                    .filter(row -> EvaluationAccess.PushTarget.SCHOOL_LEADER.name().equals(row.getPushedTo()))
                    .toList();
        }
        fillReviewerNames(rows);
        return rows;
    }

    @Transactional(readOnly=true)
    public EvaluationSubmission requireReadableSubmission(Long id) {
        var row=submission(id); access.requireReadable(student(row.getStudentId()).getUserId());
        fillReviewerNames(List.of(row)); return row;
    }

    public EvaluationSubmission requireWritableSubmission(Long id) {
        var row=submission(id); var s=student(row.getStudentId()); if(!access.reviewer()) access.requireOwnerOrAdmin(s.getUserId());
        writable(lockedPeriod(row.getPeriodId()),s,true); return row;
    }

    /** 审核人开始审核：待审核 → 审核中，记录流转与操作人；不改变计分。 */
    public EvaluationSubmission startReview(Long id) {
        access.requireReviewer();
        var row=submission(id); requireClassScope(row); requireNotSelfReview(row);
        writable(lockedPeriod(row.getPeriodId()),student(row.getStudentId()),false);
        if (row.getStatus() == ReviewStatus.IN_REVIEW) return withReviewerName(row);
        require(row.getStatus() == ReviewStatus.PENDING, "仅待审核申报可以开始审核");
        var before = AuditSnapshots.submission(row);
        var u=access.current();
        row.setStatus(ReviewStatus.IN_REVIEW);
        row.setReviewerId(u.id()); row.setReviewerName(u.name()); row.setUpdatedAt(Instant.now());
        submissions.save(row);
        recordTransition(row, ReviewStatus.PENDING, ReviewStatus.IN_REVIEW, SubmissionTransitionAction.START_REVIEW,
                null, null, "审核人开始审核");
        var after = AuditSnapshots.submission(row);
        auditLog.record(AuditEntry.of(AuditOperation.REVIEW_STARTED)
                .object(AuditObjectType.SUBMISSION, row.getId()).submission(row.getId())
                .student(row.getStudentId()).period(row.getPeriodId())
                .before(AuditSnapshots.json(before)).after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after)).remark("审核人开始审核"));
        return row;
    }

    public EvaluationSubmission review(Long id, ReviewInput in) {
        access.requireReviewer(); validateReview(in);
        return doReview(id, in);
    }

    /**
     * 推送审核材料：任课老师可以自己审核，也可以把材料转给辅导员或校领导处理。
     *
     * <p>推送只改“待办归属”与留痕，不改变申报状态与分数；重复推送以最后一次为准。
     * 校领导的申报列表只展示推送给校领导的条目，避免全校待办压垮校领导。</p>
     */
    public EvaluationSubmission pushTo(Long id, String target, String reason) {
        EvaluationAccess.PushTarget pushTarget = parsePushTarget(target);
        access.requirePushTarget(pushTarget);
        var row = submission(id);
        requireClassScope(row);
        var u = access.current();
        var before = AuditSnapshots.submission(row);
        row.setPushedTo(pushTarget.name());
        row.setPushedBy(u.id());
        row.setPushedByName(actorName());
        row.setPushedAt(Instant.now());
        row.setPushReason(reason == null || reason.isBlank() ? null : text(reason, 500, "推送说明"));
        row.setUpdatedAt(Instant.now());
        submissions.save(row);
        var after = AuditSnapshots.submission(row);
        auditLog.record(AuditEntry.of(AuditOperation.SUBMISSION_PUSHED)
                .object(AuditObjectType.SUBMISSION, row.getId()).submission(row.getId())
                .student(row.getStudentId()).period(row.getPeriodId())
                .before(AuditSnapshots.json(before)).after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason("推送审核材料给" + (pushTarget == EvaluationAccess.PushTarget.SCHOOL_LEADER ? "校领导" : "辅导员"))
                .remark(row.getPushReason()));
        log(row.getId(), row.getStudentId(), row.getPeriodId(), "PUSHED",
                "推送给" + pushTarget.name() + "；说明=" + (row.getPushReason() == null ? "无" : row.getPushReason()));
        return withReviewerName(row);
    }

    private static EvaluationAccess.PushTarget parsePushTarget(String target) {
        if (target == null || target.isBlank()) return null;
        try {
            return EvaluationAccess.PushTarget.valueOf(target.strip().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw BizException.badRequest("推送对象仅支持 COUNSELOR（辅导员）或 SCHOOL_LEADER（校领导）");
        }
    }

    /** 班主任只能审核/推送自己绑定班级的申报。 */
    private void requireClassScope(EvaluationSubmission row) {
        access.requireClassAccess(student(row.getStudentId()).getClassName());
    }

    /** 审核人撤回自己发起的审核：审核中 → 待审核，不删除任何历史。 */
    public EvaluationSubmission withdrawReview(Long id, String reason) {
        access.requireReviewer();
        var row = submission(id);
        requireClassScope(row);
        writable(lockedPeriod(row.getPeriodId()), student(row.getStudentId()), false);
        require(row.getStatus() == ReviewStatus.IN_REVIEW, "仅审核中的申报可以撤回审核");
        String why = defaultReason(reason, "审核人撤回审核，退回待审核");
        var before = AuditSnapshots.submission(row);
        row.setStatus(ReviewStatus.PENDING);
        row.setReviewerId(null);
        row.setReviewedAt(null);
        row.setUpdatedAt(Instant.now());
        submissions.save(row);
        recordTransition(row, ReviewStatus.IN_REVIEW, ReviewStatus.PENDING,
                SubmissionTransitionAction.WITHDRAW_REVIEW, null, why, "撤回审核");
        var after = AuditSnapshots.submission(row);
        auditLog.record(AuditEntry.of(AuditOperation.REVIEW_WITHDRAWN)
                .object(AuditObjectType.SUBMISSION, row.getId()).submission(row.getId())
                .student(row.getStudentId()).period(row.getPeriodId())
                .before(AuditSnapshots.json(before)).after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after)).reason(why));
        return row;
    }

    /**
     * 审核实际处理逻辑。单条审核与批量审核共用；
     * 批量调用方通过 REQUIRES_NEW 事务模板隔离每条结果，失败条目不会回滚其他条目。
     */
    private EvaluationSubmission doReview(Long id, ReviewInput in) {
        var row=submission(id); requireClassScope(row); requireNotSelfReview(row);
        writable(lockedPeriod(row.getPeriodId()),student(row.getStudentId()),false);
        var from=row.getStatus();
        var before=AuditSnapshots.submission(row);
        BigDecimal beforeScore=row.getApprovedScore();
        List<RejectionReason> codes=parseReasonCodes(in.rejectionReasonCodes());
        String reason=null;
        Long duplicateOfId=null;
        if (in.status() == ReviewStatus.DUPLICATE) {
            duplicateOfId = validateRetained(row, in.duplicateOfId());
            reason = duplicateReason(in.rejectionReason());
        } else if (in.status() != ReviewStatus.APPROVED) {
            reason = composeReason(codes, in.rejectionReason());
        }
        var u=access.current();
        row.setStatus(in.status());
        row.setApprovedScore(in.status()==ReviewStatus.APPROVED ? in.approvedScore() : null);
        row.setRejectionReason(reason);
        row.setRejectionReasonCodes(codes.isEmpty() ? null : codes.stream().map(Enum::name).collect(Collectors.joining(",")));
        row.setDuplicateOfId(duplicateOfId);
        row.setReviewerId(u.id()); row.setReviewerName(u.name()); row.setReviewedAt(Instant.now()); row.setUpdatedAt(Instant.now());
        submissions.save(row);
        recordTransition(row, from, in.status(), actionFor(in.status()),
                codes.isEmpty() ? null : codes.stream().map(Enum::name).collect(Collectors.joining(",")),
                reason, optional(in.remark(),1000,"审核备注"));
        if (in.status() == ReviewStatus.DUPLICATE) {
            // 重复判定写入独立审计动作：保留原始申报内容快照、审核人、判定时间与保留条目，便于复议回溯。
            log(id,row.getStudentId(),row.getPeriodId(),"DUPLICATE_MARKED",
                    "重复申报，不予计分；保留申报=" + (duplicateOfId == null ? "未指定" : "#" + duplicateOfId)
                            + "；依据=" + reason + "；内容快照=" + contentSnapshot(row));
        } else {
            log(id,row.getStudentId(),row.getPeriodId(),"REVIEWED",
                    in.status()+" score="+row.getApprovedScore()+" reason="+row.getRejectionReason());
        }
        AuditOperation operation = reviewOperation(from, in.status(), beforeScore, row.getApprovedScore());
        var after = AuditSnapshots.submission(row);
        auditLog.record(AuditEntry.of(operation)
                .object(AuditObjectType.SUBMISSION, row.getId()).submission(row.getId())
                .student(row.getStudentId()).period(row.getPeriodId())
                .before(AuditSnapshots.json(before)).after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason(AuditSnapshots.reason(reason, approvedReason(in.status(), row.getApprovedScore())))
                .remark(optional(in.remark(),1000,"审核备注")));
        changed(row); return row;
    }

    /** 审核结果与“原已通过”的改判分别落不同操作类型，便于按复议改判筛选。 */
    private static AuditOperation reviewOperation(ReviewStatus from, ReviewStatus to,
                                                  BigDecimal beforeScore, BigDecimal afterScore) {
        if (from == ReviewStatus.APPROVED
                && (to != ReviewStatus.APPROVED || !Objects.equals(beforeScore, afterScore))) {
            return AuditOperation.REVIEW_RECONSIDERED;
        }
        return switch (to) {
            case APPROVED -> AuditOperation.REVIEW_APPROVED;
            case REJECTED -> AuditOperation.REVIEW_REJECTED;
            case RETURNED -> AuditOperation.REVIEW_RETURNED;
            case DUPLICATE -> AuditOperation.REVIEW_DUPLICATE;
            case INVALID -> AuditOperation.REVIEW_INVALID;
            default -> AuditOperation.UPDATE_STATUS;
        };
    }

    private static String approvedReason(ReviewStatus status, BigDecimal score) {
        if (status != ReviewStatus.APPROVED) return status == null ? null : "审核结果=" + status.name();
        return "审核通过，计分=" + (score == null ? "—" : score.stripTrailingZeros().toPlainString());
    }

    /**
     * 批量审核：逐条独立事务处理，成功后立即回写；单条失败只记录明细，不影响其余条目。
     * 批量通过前会拦截需要人工甄别的条目（同类别/同事项重复、材料未就绪、跨申报近似图片），
     * 这类条目不会被批量操作自动放行。
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public BatchReviewResult batchReview(BatchReviewInput in) {
        access.requireReviewer();
        require(in!=null && in.ids()!=null && !in.ids().isEmpty() && in.ids().size()<=200,"批量审核数量必须为1至200");
        require(in.ids().stream().allMatch(Objects::nonNull),"申报ID不能为空");
        validateReview(in.review());
        List<Long> ids = List.copyOf(new LinkedHashSet<>(in.ids()));
        List<Long> successIds = new ArrayList<>();
        List<BatchReviewFailure> failures = new ArrayList<>();
        for (Long id : ids) {
            try {
                String blocked = batchBlockReason(id, in.review());
                if (blocked != null) {
                    failures.add(new BatchReviewFailure(id, submissionTitle(id), blocked));
                    continue;
                }
                batchItemTransaction.execute(status -> {
                    doReview(id, in.review());
                    return null;
                });
                successIds.add(id);
            } catch (RuntimeException ex) {
                failures.add(new BatchReviewFailure(id, submissionTitle(id), failureMessage(ex)));
            }
        }
        log(null, null, null, "BATCH_REVIEWED",
                "批量" + in.review().status() + "：共" + ids.size() + "条，成功" + successIds.size()
                        + "条，失败" + failures.size() + "条；成功ID=" + successIds
                        + (failures.isEmpty() ? "" : "；失败ID=" + failures.stream().map(BatchReviewFailure::id).toList()));
        auditLog.record(AuditEntry.of(reviewOperation(null, in.review().status(), null, null))
                .object(AuditObjectType.SUBMISSION, null)
                .reason("批量" + in.review().status().getLabel() + "：共" + ids.size() + "条，成功"
                        + successIds.size() + "条，失败" + failures.size() + "条")
                .remark("成功ID=" + successIds + (failures.isEmpty() ? "" : "；失败ID="
                        + failures.stream().map(BatchReviewFailure::id).toList())));
        return new BatchReviewResult(ids.size(), successIds.size(), failures.size(),
                List.copyOf(successIds), List.copyOf(failures));
    }

    /** 批量通过前的硬性甄别；返回非空字符串表示本条不能进入批量操作，需单条处理。 */
    private String batchBlockReason(Long id, ReviewInput review) {
        var row = submissions.findById(id).orElse(null);
        if (row == null || row.isDeleted()) return "申报不存在或已被撤回";
        if (row.getStatus() != ReviewStatus.PENDING && row.getStatus() != ReviewStatus.IN_REVIEW) {
            return "当前状态为“" + row.getStatus().getLabel() + "”，仅待审核/审核中可以批量审核";
        }
        if (review.status() != ReviewStatus.APPROVED) return null;
        DuplicateHint hint = buildHint(row.getStudentId(), row.getPeriodId(), row.getCategory(), row.getTitle(), row.getId());
        if (hint.duplicate()) {
            String candidates = hint.candidates().stream().limit(3)
                    .map(c -> "#" + c.id()).collect(Collectors.joining("、"));
            return "同学生、同周期存在同类别或同事项申报（" + candidates + "），需人工逐条比对后单独决定";
        }
        List<EvaluationMaterial> rows = materials.findActiveBySubmissionId(row.getId());
        if (rows.stream().anyMatch(m -> m.getStatus() == MaterialStatus.PROCESSING)) {
            return "材料水印尚未生成完成，需等待材料齐全后单条通过";
        }
        if (rows.stream().anyMatch(m -> m.getStatus() == MaterialStatus.FAILED)) {
            return "存在水印生成失败的材料，需学生重新上传并单条核对后通过";
        }
        if (rows.stream().anyMatch(m -> m.getDuplicateSubmissionId() != null)) {
            return "发现跨申报近似图片线索，需人工比对后单条决定";
        }
        return null;
    }

    private String submissionTitle(Long id) {
        return submissions.findById(id).map(EvaluationSubmission::getTitle).orElse(null);
    }

    private static String failureMessage(RuntimeException ex) {
        if (ex instanceof BizException && ex.getMessage() != null && !ex.getMessage().isBlank()) return ex.getMessage();
        String message = ex.getMessage();
        return message == null || message.isBlank() ? "处理失败，请单独重试" : "处理失败：" + message;
    }

    /**
     * 删除申报：默认软删除，内容、材料、流转与审计全部物理保留。
     * 删除原因必填，操作人、时间、前后快照写入独立审计日志。
     */
    public void delete(Long id, String reason) {
        var row=requireWritableSubmission(id); var from=row.getStatus();
        String why = text(reason, 1000, "删除原因");
        var before = AuditSnapshots.submission(row);
        row.setDeleted(true);
        row.setDeletedAt(Instant.now());
        row.setDeletedBy(access.current().id());
        row.setDeleteReason(why);
        row.setUpdatedAt(Instant.now());
        submissions.save(row);
        recordTransition(row, from, null, SubmissionTransitionAction.WITHDRAW, null, why,
                access.reviewer() ? "管理员删除申报，数据软删除保留" : "学生主动撤回申报，数据软删除保留");
        log(id,row.getStudentId(),row.getPeriodId(),"DELETED","软删除申报：" + why);
        var after = AuditSnapshots.submission(row);
        auditLog.record(AuditEntry.of(AuditOperation.DELETE_SUBMISSION)
                .object(AuditObjectType.SUBMISSION, id).submission(id)
                .student(row.getStudentId()).period(row.getPeriodId())
                .before(AuditSnapshots.json(before)).after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason(why)
                .remark(access.reviewer() ? "管理员删除申报" : "学生主动撤回申报"));
        events.publishEvent(new SubmissionDeletingEvent(id, why, access.current().id()));
        changed(row);
    }

    public void materialChanged(Long id,String action,String detail) {
        var row=requireWritableSubmission(id); var from=row.getStatus();
        var before=AuditSnapshots.submission(row);
        resetReview(row); submissions.save(row); audit(id,action,detail);
        if (from != null && from != ReviewStatus.PENDING) {
            recordTransition(row, from, ReviewStatus.PENDING, SubmissionTransitionAction.MATERIAL_CHANGED,
                    null, null, detail == null ? "材料变更，审核重置为待审核" : detail);
        }
        var after=AuditSnapshots.submission(row);
        auditLog.record(AuditEntry.of(AuditOperation.UPDATE_STATUS)
                .object(AuditObjectType.SUBMISSION, id).submission(id)
                .student(row.getStudentId()).period(row.getPeriodId())
                .before(AuditSnapshots.json(before)).after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason(detail == null ? "材料变更，审核重置为待审核" : detail)
                .remark("材料动作=" + action));
        changed(row);
    }

    public void audit(Long id,String action,String detail) {
        var row=requireReadableSubmission(id); log(id,row.getStudentId(),row.getPeriodId(),text(action,64,"审计动作"),optional(detail,4000,"审计详情"));
    }

    @Transactional(readOnly=true)
    public List<EvaluationAudit> auditTrail(Long id) {
        // 已软删除的申报仍保留完整审计历史，仅审核端可凭 ID 追溯。
        var row = submissions.findById(id);
        if (row.isEmpty() || row.get().isDeleted()) access.requireReviewer();
        else requireReadableSubmission(id);
        return audits.findBySubmissionIdOrderByCreatedAtAsc(id);
    }

    /** 单条申报的完整流转链，按时间正序；学生只能查看本人申报。 */
    @Transactional(readOnly=true)
    public List<EvaluationSubmissionTransition> transitions(Long id) {
        var row = submissions.findById(id);
        if (row.isEmpty() || row.get().isDeleted()) access.requireReviewer();
        else requireReadableSubmission(id);
        return transitionLogs.findBySubmissionIdOrderByCreatedAtAscIdAsc(id);
    }

    /** 管理员按周期导出全部流转记录（CSV 由控制层生成）。 */
    @Transactional(readOnly=true)
    public List<EvaluationSubmissionTransition> transitionsForExport(Long periodId) {
        access.requireExport();
        period(periodId);
        return transitionLogs.findByPeriodIdOrderByCreatedAtAscIdAsc(periodId);
    }

    /** 软提醒候选：同类别必选，标题归一化后相同也视为同一事项；不改变任何数据。 */
    private DuplicateHint buildHint(Long studentId, Long periodId, EvaluationCategory category, String title, Long excludeId) {
        String normalizedTitle = normalizedTitle(title);
        Map<Long, DuplicateCandidate> candidates = new LinkedHashMap<>();
        for (var other : submissions.findActiveByPeriodIdAndStudentId(periodId, studentId)) {
            if (Objects.equals(other.getId(), excludeId)) continue;
            boolean sameCategory = other.getCategory() == category;
            boolean sameTitle = !normalizedTitle.isEmpty() && normalizedTitle.equals(normalizedTitle(other.getTitle()));
            if (!sameCategory && !sameTitle) continue;
            candidates.putIfAbsent(other.getId(), new DuplicateCandidate(other.getId(), other.getTitle(),
                    other.getCategory(), other.getStatus(), other.getUpdatedAt(), sameCategory ? "CATEGORY" : "TITLE"));
        }
        List<DuplicateCandidate> ordered = candidates.values().stream()
                .sorted(Comparator.comparingInt((DuplicateCandidate c) -> c.status() == ReviewStatus.PENDING ? 0 : 1)
                        .thenComparing(DuplicateCandidate::updatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(20)
                .toList();
        if (ordered.isEmpty()) return new DuplicateHint(false, null, List.of());
        DuplicateCandidate pending = ordered.stream().filter(c -> c.status() == ReviewStatus.PENDING).findFirst().orElse(null);
        DuplicateCandidate example = pending != null ? pending : ordered.get(0);
        String scope = pending != null ? "该类别" : "该类别或该事项";
        String state = pending != null ? "在审记录" : "历史申报记录";
        String message = scope + "你已有一条" + state + "（#" + example.id() + " "
                + (example.title() == null ? "未命名" : example.title()) + "，"
                + statusLabel(example.status()) + "），确认是否重复申报？";
        return new DuplicateHint(true, message, ordered);
    }

    private Long validateRetained(EvaluationSubmission row, Long duplicateOfId) {
        if (duplicateOfId == null) return null;
        require(!duplicateOfId.equals(row.getId()), "不能将申报指定为自身重复");
        var retained = submissions.findById(duplicateOfId)
                .orElseThrow(() -> BizException.badRequest("保留的申报不存在"));
        require(!retained.isDeleted(), "保留的申报已被删除");
        require(retained.getStudentId().equals(row.getStudentId()) && retained.getPeriodId().equals(row.getPeriodId()),
                "保留的申报必须属于同一学生和周期");
        require(retained.getStatus() != ReviewStatus.DUPLICATE, "不能保留已标记为重复的申报");
        return duplicateOfId;
    }

    /** 统一审核意见口径，保证数据库里始终带“重复申报，不予计分”前缀，且必须有判定依据。 */
    private static String duplicateReason(String reason) {
        require(reason != null && !reason.isBlank(), "重复申报必须说明判定依据");
        String prefix = DUPLICATE_REASON_PREFIX + "：";
        String body = reason.strip().startsWith(DUPLICATE_REASON_PREFIX)
                ? reason.strip().substring(DUPLICATE_REASON_PREFIX.length()).replaceFirst("^[：:]\\s*", "")
                : reason.strip();
        require(!body.isBlank(), "重复申报必须说明判定依据");
        int max = 1000 - prefix.length();
        return prefix + (body.length() > max ? body.substring(0, max) : body);
    }

    /** 预设原因 + 文字补充组合为一条完整理由；只选预设也可提交，完全为空会被校验拦截。 */
    private static String composeReason(List<RejectionReason> codes, String supplement) {
        String labels = codes.stream().map(RejectionReason::getLabel).distinct().collect(Collectors.joining("；"));
        String extra = supplement == null ? "" : supplement.strip();
        String composed = labels.isEmpty() ? extra : (extra.isEmpty() ? labels : labels + "：" + extra);
        return composed.length() > 1000 ? composed.substring(0, 1000) : composed;
    }

    private static List<RejectionReason> parseReasonCodes(List<String> codes) {
        if (codes == null || codes.isEmpty()) return List.of();
        LinkedHashSet<RejectionReason> parsed = new LinkedHashSet<>();
        for (String code : codes) {
            require(code != null && !code.isBlank(), "预设理由编码不能为空");
            try {
                parsed.add(RejectionReason.valueOf(code.strip().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                throw BizException.badRequest("未知的预设理由：" + code);
            }
        }
        return List.copyOf(parsed);
    }

    private static SubmissionTransitionAction actionFor(ReviewStatus status) {
        return switch (status) {
            case APPROVED -> SubmissionTransitionAction.APPROVE;
            case REJECTED -> SubmissionTransitionAction.REJECT;
            case RETURNED -> SubmissionTransitionAction.RETURN;
            case DUPLICATE -> SubmissionTransitionAction.MARK_DUPLICATE;
            case INVALID -> SubmissionTransitionAction.MARK_INVALID;
            default -> throw BizException.badRequest("审核结果状态不合法");
        };
    }

    private void recordTransition(EvaluationSubmission row, ReviewStatus from, ReviewStatus to,
                                  SubmissionTransitionAction action, String reasonCodes, String reason, String remark) {
        var t=new EvaluationSubmissionTransition();
        t.setSubmissionId(row.getId()); t.setStudentId(row.getStudentId()); t.setPeriodId(row.getPeriodId());
        t.setFromStatus(from); t.setToStatus(to); t.setAction(action);
        var u=access.current();
        t.setActorUserId(u.id()); t.setActorAccount(u.account()); t.setActorName(u.name());
        t.setActorRole(u.authorities()==null ? null : String.join(",", new TreeSet<>(u.authorities())));
        t.setReasonCodes(reasonCodes); t.setReason(reason); t.setRemark(remark);
        t.setCreatedAt(Instant.now());
        transitionLogs.save(t);
    }

    private void fillReviewerNames(List<EvaluationSubmission> rows) {
        var ids = rows.stream().map(EvaluationSubmission::getReviewerId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) return;
        Map<Long,String> names = new HashMap<>();
        users.findAllById(ids).forEach(u -> names.put(u.getId(), u.getDisplayName()));
        rows.forEach(row -> row.setReviewerName(names.get(row.getReviewerId())));
    }

    private EvaluationSubmission withReviewerName(EvaluationSubmission row) {
        fillReviewerNames(List.of(row));
        return row;
    }

    private static String candidateSummary(DuplicateHint hint) {
        String joined = hint.candidates().stream().limit(5)
                .map(c -> "#" + c.id() + "(" + statusLabel(c.status()) + ")")
                .collect(Collectors.joining("、"));
        int rest = hint.candidates().size() - Math.min(5, hint.candidates().size());
        return joined + (rest > 0 ? " 等" + hint.candidates().size() + "条" : "");
    }

    private static String contentSnapshot(EvaluationSubmission row) {
        return "title=" + (row.getTitle() == null ? "" : row.getTitle())
                + "; category=" + row.getCategory()
                + "; description=" + abbreviate(row.getDescription(), 1200);
    }

    private static String abbreviate(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    private static String normalizedTitle(String value) {
        if (value == null) return "";
        return Normalizer.normalize(value, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT)
                .replaceAll("[\\p{P}\\s]+", "");
    }

    private static String statusLabel(ReviewStatus status) {
        return status == null ? "未知状态" : status.getLabel();
    }

    private void log(Long submissionId,Long studentId,Long periodId,String action,String detail) {
        var a=new EvaluationAudit(); a.setSubmissionId(submissionId);a.setStudentId(studentId);a.setPeriodId(periodId);
        var u=access.current();
        a.setActorUserId(u.id());a.setActorAccount(u.account());a.setActorName(u.name());
        a.setAction(action);a.setDetail(detail);a.setCreatedAt(Instant.now());audits.save(a);
    }

    static void validateReview(ReviewInput in) {
        require(in!=null && in.status()!=null,"审核状态必填");
        require(REVIEW_RESULTS.contains(in.status()),"审核结果状态不合法");
        if(in.status()==ReviewStatus.APPROVED) {
            require(in.approvedScore()!=null,"通过审核必须填写人工分数");
            require(in.approvedScore().scale()<=4 && in.approvedScore().abs().compareTo(new BigDecimal("99999999.9999"))<=0,"分数最多8位整数和4位小数");
        } else require(in.approvedScore()==null,"非通过状态不得填写有效分数");
        if(in.status()!=ReviewStatus.APPROVED) {
            boolean hasText = in.rejectionReason()!=null && !in.rejectionReason().isBlank();
            boolean hasCodes = in.rejectionReasonCodes()!=null && !in.rejectionReasonCodes().isEmpty();
            require(hasText || hasCodes, "驳回、退回补充、重复申报或标记无效必须填写理由");
            if(in.status()==ReviewStatus.DUPLICATE) require(hasText, "重复申报必须说明判定依据");
            parseReasonCodes(in.rejectionReasonCodes());
            optional(in.rejectionReason(),1000,"审核理由");
        }
        optional(in.remark(),1000,"审核备注");
        if(in.status()!=ReviewStatus.DUPLICATE) require(in.duplicateOfId()==null,"仅重复申报可指定保留条目");
    }

    static void writable(EvaluationPeriod p,EvaluationStudent s,boolean submissionWindow) {
        require(!p.isArchived(),"归档周期禁止修改");
        // 冻结只拦截学生侧的新申报/材料写入；审核环节仍须按既有流程处理冻结前的在途申报。
        if (submissionWindow) require(!s.isGraduatedFrozen(),"账号已冻结，无法申报");
        require(p.getClassName().equals(s.getClassName()),"学生班级与周期不匹配");
        if(submissionWindow) {
            require(p.isAcceptingWrites(Instant.now()),"申报通道未开放或已关闭");
        }
    }

    /**
     * 修改后回到待审核。保留最近一次审核人、审核时间、驳回理由与预设原因，
     * 作为“上次审核意见”供学生查看；完整历史仍在流转日志中逐条留存。
     */
    private void resetReview(EvaluationSubmission row) {
        row.setStatus(ReviewStatus.PENDING);row.setApprovedScore(null);row.setDuplicateOfId(null);
        // 内容变更后旧的推送作废：新的材料需要重新推送，避免校领导看到过期材料。
        row.setPushedTo(null);row.setPushedBy(null);row.setPushedByName(null);
        row.setPushedAt(null);row.setPushReason(null);
        row.setUpdatedAt(Instant.now());
    }

    private void changed(EvaluationSubmission row) { events.publishEvent(new EvaluationChangedEvent(row.getPeriodId(),row.getStudentId(),EvaluationChangedEvent.Kind.STUDENT_CHANGED)); }
    private EvaluationStudent student(Long id) { return students.findById(id).orElseThrow(()->BizException.notFound("学生")); }

    /** 审计文案里的操作人：优先姓名，其次账号 */
    private String actorName() {
        var u = access.current();
        return u.name() == null || u.name().isBlank() ? String.valueOf(u.account()) : u.name();
    }

    /**
     * 自审隔离：当前登录人不得审核「本人账号对应学生档案」的申报。
     * 之前 reviewer 可以对自己提交的申报直接点通过，等于自报自批刷分。
     */
    private void requireNotSelfReview(EvaluationSubmission row) {
        var me = access.current();
        var s = student(row.getStudentId());
        if (me.id() != null && me.id().equals(s.getUserId())) {
            throw BizException.forbidden("不能审核本人的申报");
        }
    }
    private EvaluationPeriod lockedPeriod(Long id) { return periods.lockById(id).orElseThrow(()->BizException.notFound("周期")); }
    private EvaluationPeriod period(Long id) { return periods.findById(id).orElseThrow(()->BizException.notFound("周期")); }
    private EvaluationSubmission submission(Long id) {
        var row = submissions.findById(id).orElseThrow(() -> BizException.notFound("申报"));
        if (row.isDeleted()) throw BizException.notFound("申报");
        return row;
    }
    private static String defaultReason(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : text(value, 1000, "操作原因");
    }
    private static String text(String value,int max,String name) { require(value!=null && !value.isBlank(),name+"不能为空"); return optional(value.trim(),max,name); }
    private static String optional(String value,int max,String name) { require(value==null || value.length()<=max,name+"超出长度限制"); return value; }
    private static void require(boolean condition,String message) { if(!condition) throw BizException.badRequest(message); }
}
