package com.example.one_stop_network.evaluation.submission;

import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.domain.*;
import com.example.one_stop_network.evaluation.repository.*;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
public class EvaluationSubmissionService {
    private static final String DUPLICATE_REASON_PREFIX = "重复申报，不予计分";

    private final EvaluationStudentRepository students;
    private final EvaluationPeriodRepository periods;
    private final EvaluationSubmissionRepository submissions;
    private final EvaluationAuditRepository audits;
    private final UserRepository users;
    private final EvaluationAccess access;
    private final ApplicationEventPublisher events;
    public EvaluationSubmissionService(EvaluationStudentRepository students, EvaluationPeriodRepository periods,
            EvaluationSubmissionRepository submissions, EvaluationAuditRepository audits, UserRepository users,
            EvaluationAccess access, ApplicationEventPublisher events) {
        this.students=students; this.periods=periods; this.submissions=submissions; this.audits=audits;
        this.users=users; this.access=access; this.events=events;
    }
    public record StudentInput(Long userId, String studentNumber, String className, boolean graduatedFrozen) {}
    public record SubmissionInput(Long studentId, Long periodId, EvaluationCategory category, String title, String description) {}
    public record ReviewInput(ReviewStatus status, BigDecimal approvedScore, String rejectionReason, Long duplicateOfId) {
        /** 兼容既有调用方：不指定保留条目。 */
        public ReviewInput(ReviewStatus status, BigDecimal approvedScore, String rejectionReason) {
            this(status, approvedScore, rejectionReason, null);
        }
    }
    public record BatchReviewInput(List<Long> ids, ReviewInput review) {}
    public record DuplicateCandidate(Long id, String title, EvaluationCategory category, ReviewStatus status,
                                     Instant updatedAt, String matchedOn) {}
    public record DuplicateHint(boolean duplicate, String message, List<DuplicateCandidate> candidates) {}

    public EvaluationStudent saveStudent(Long id, StudentInput in) {
        access.requireAdmin(); require(in != null && in.userId()!=null, "必须指定现有用户");
        require(users.existsById(in.userId()), "关联用户不存在");
        EvaluationStudent s = id == null ? new EvaluationStudent() : student(id);
        if (id != null) {
            require(!s.isGraduatedFrozen(), "毕业冻结学生不可修改");
            require(s.getUserId().equals(in.userId()), "学生关联用户不可更换");
            if (!Objects.equals(s.getClassName(), in.className())) {
                require(submissions.findAll().stream().noneMatch(x -> x.getStudentId().equals(id)), "已有申报的学生不可更换班级");
            }
        }
        String number=text(in.studentNumber(),64,"学号");
        require(students.findAll().stream().noneMatch(other->!Objects.equals(other.getId(),id) && (other.getUserId().equals(in.userId()) || other.getStudentNumber().equals(number))),"用户或学号已经关联学生");
        s.setUserId(in.userId()); s.setStudentNumber(number);
        s.setClassName(text(in.className(),128,"班级")); s.setGraduatedFrozen(in.graduatedFrozen());
        students.save(s); log(null,s.getId(),null,"STUDENT_SAVED","学生资料保存");
        if (s.isGraduatedFrozen()) periods.findAll().stream().filter(p->p.getClassName().equals(s.getClassName()) && !p.isArchived())
                .forEach(p->{
                    log(null,s.getId(),p.getId(),"STUDENT_FROZEN","毕业冻结，排除后续计算");
                    events.publishEvent(new EvaluationChangedEvent(p.getId(),s.getId(),EvaluationChangedEvent.Kind.STUDENT_CHANGED));
                });
        return s;
    }
    @Transactional(readOnly=true)
    public List<EvaluationStudent> listStudents() {
        if (access.reviewer()) return students.findAll();
        return students.findByUserId(access.current().id()).map(List::of).orElseGet(List::of);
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
        var s=student(in.studentId()); if(id==null || !access.reviewer()) access.requireOwnerOrAdmin(s.getUserId());
        var p=lockedPeriod(in.periodId()); writable(p,s,true);
        EvaluationSubmission row = id == null ? new EvaluationSubmission() : requireWritableSubmission(id);
        if(id!=null) require(row.getStudentId().equals(in.studentId()) && row.getPeriodId().equals(in.periodId()),"申报归属不可更改");
        row.setStudentId(s.getId()); row.setPeriodId(p.getId()); row.setCategory(in.category());
        row.setTitle(text(in.title(),255,"标题")); row.setDescription(optional(in.description(),4000,"说明"));
        resetReview(row); submissions.save(row);
        log(row.getId(),row.getStudentId(),row.getPeriodId(),"SAVED","最后保存覆盖原内容，审核重置");
        // 重复申报不做硬拦截；学生确认软提醒后继续提交时，把风险记录进审计供后续人工甄别。
        if (id == null) {
            DuplicateHint hint = buildHint(row.getStudentId(), row.getPeriodId(), row.getCategory(), row.getTitle(), row.getId());
            if (hint.duplicate()) {
                log(row.getId(),row.getStudentId(),row.getPeriodId(),"DUPLICATE_RISK_ACKNOWLEDGED",
                        "软提醒后仍提交：" + hint.message() + "；候选=" + candidateSummary(hint));
            }
        }
        changed(row); return row;
    }
    @Transactional(readOnly=true)
    public List<EvaluationSubmission> listSubmissions(Long periodId) {
        period(periodId);
        if(access.reviewer()) return submissions.findByPeriodId(periodId);
        var s=students.findByUserId(access.current().id()).orElseThrow(()->BizException.notFound("学生资料"));
        return submissions.findByPeriodIdAndStudentId(periodId,s.getId());
    }
    @Transactional(readOnly=true)
    public EvaluationSubmission requireReadableSubmission(Long id) {
        var row=submission(id); access.requireReadable(student(row.getStudentId()).getUserId()); return row;
    }
    public EvaluationSubmission requireWritableSubmission(Long id) {
        var row=submission(id); var s=student(row.getStudentId()); if(!access.reviewer()) access.requireOwnerOrAdmin(s.getUserId());
        writable(lockedPeriod(row.getPeriodId()),s,true); return row;
    }
    public EvaluationSubmission review(Long id, ReviewInput in) {
        access.requireReviewer(); validateReview(in);
        var row=submission(id); writable(lockedPeriod(row.getPeriodId()),student(row.getStudentId()),false);
        Long duplicateOfId = null;
        String reason = optional(in.rejectionReason(),1000,"审核理由");
        if (in.status() == ReviewStatus.DUPLICATE) {
            duplicateOfId = validateRetained(row, in.duplicateOfId());
            reason = duplicateReason(reason);
        }
        row.setStatus(in.status());
        row.setApprovedScore(in.status()==ReviewStatus.APPROVED ? in.approvedScore() : null);
        row.setRejectionReason(reason);
        row.setDuplicateOfId(duplicateOfId);
        row.setReviewerId(access.current().id()); row.setReviewedAt(Instant.now()); row.setUpdatedAt(Instant.now());
        submissions.save(row);
        if (in.status() == ReviewStatus.DUPLICATE) {
            // 重复判定写入独立审计动作：保留原始申报内容快照、审核人、判定时间与保留条目，便于复议回溯。
            log(id,row.getStudentId(),row.getPeriodId(),"DUPLICATE_MARKED",
                    "重复申报，不予计分；保留申报=" + (duplicateOfId == null ? "未指定" : "#" + duplicateOfId)
                            + "；依据=" + reason + "；内容快照=" + contentSnapshot(row));
        } else {
            log(id,row.getStudentId(),row.getPeriodId(),"REVIEWED",
                    in.status()+" score="+row.getApprovedScore()+" reason="+row.getRejectionReason());
        }
        changed(row); return row;
    }
    public List<EvaluationSubmission> batchReview(BatchReviewInput in) {
        access.requireReviewer(); require(in!=null && in.ids()!=null && !in.ids().isEmpty() && in.ids().size()<=200,"批量审核数量必须为1至200");
        require(in.ids().stream().allMatch(Objects::nonNull),"申报ID不能为空"); validateReview(in.review());
        return new LinkedHashSet<>(in.ids()).stream().map(id->review(id,in.review())).toList();
    }
    public void delete(Long id) {
        var row=requireWritableSubmission(id); audit(id,"DELETED","物理删除申报");
        events.publishEvent(new SubmissionDeletingEvent(id)); submissions.delete(row); changed(row);
    }
    public void materialChanged(Long id,String action,String detail) {
        var row=requireWritableSubmission(id); resetReview(row); submissions.save(row); audit(id,action,detail); changed(row);
    }
    public void audit(Long id,String action,String detail) {
        var row=requireReadableSubmission(id); log(id,row.getStudentId(),row.getPeriodId(),text(action,64,"审计动作"),optional(detail,4000,"审计详情"));
    }
    @Transactional(readOnly=true)
    public List<EvaluationAudit> auditTrail(Long id) {
        // Deleted submissions retain their audit trail for staff only.
        if (submissions.existsById(id)) requireReadableSubmission(id); else access.requireReviewer();
        return audits.findBySubmissionIdOrderByCreatedAtAsc(id);
    }

    /** 软提醒候选：同类别必选，标题归一化后相同也视为同一事项；不改变任何数据。 */
    private DuplicateHint buildHint(Long studentId, Long periodId, EvaluationCategory category, String title, Long excludeId) {
        String normalizedTitle = normalizedTitle(title);
        Map<Long, DuplicateCandidate> candidates = new LinkedHashMap<>();
        for (var other : submissions.findByPeriodIdAndStudentId(periodId, studentId)) {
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
        require(retained.getStudentId().equals(row.getStudentId()) && retained.getPeriodId().equals(row.getPeriodId()),
                "保留的申报必须属于同一学生和周期");
        require(retained.getStatus() != ReviewStatus.DUPLICATE, "不能保留已标记为重复的申报");
        return duplicateOfId;
    }

    /** 统一审核意见口径，保证数据库里始终带“重复申报，不予计分”前缀，且必须有判定依据。 */
    private static String duplicateReason(String reason) {
        String prefix = DUPLICATE_REASON_PREFIX + "：";
        String body = reason.startsWith(DUPLICATE_REASON_PREFIX)
                ? reason.substring(DUPLICATE_REASON_PREFIX.length()).replaceFirst("^[：:]\\s*", "")
                : reason;
        require(!body.isBlank(), "重复申报必须说明判定依据");
        int max = 1000 - prefix.length();
        return prefix + (body.length() > max ? body.substring(0, max) : body);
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
        if (status == null) return "未知状态";
        return switch (status) {
            case PENDING -> "待审核";
            case APPROVED -> "已通过";
            case REJECTED -> "已驳回";
            case DUPLICATE -> "重复申报";
        };
    }

    private void log(Long submissionId,Long studentId,Long periodId,String action,String detail) {
        var a=new EvaluationAudit(); a.setSubmissionId(submissionId);a.setStudentId(studentId);a.setPeriodId(periodId);
        var u=access.current();
        a.setActorUserId(u.id());a.setActorAccount(u.account());a.setActorName(u.name());
        a.setAction(action);a.setDetail(detail);a.setCreatedAt(Instant.now());audits.save(a);
    }
    static void validateReview(ReviewInput in) {
        require(in!=null && in.status()!=null,"审核状态必填");
        if(in.status()==ReviewStatus.APPROVED) {
            require(in.approvedScore()!=null,"通过审核必须填写人工分数");
            require(in.approvedScore().scale()<=4 && in.approvedScore().abs().compareTo(new BigDecimal("99999999.9999"))<=0,"分数最多8位整数和4位小数");
        } else require(in.approvedScore()==null,"非通过状态不得填写有效分数");
        if(in.status()==ReviewStatus.REJECTED || in.status()==ReviewStatus.DUPLICATE) text(in.rejectionReason(),1000,"拒绝或重复理由");
        if(in.status()!=ReviewStatus.DUPLICATE) require(in.duplicateOfId()==null,"仅重复申报可指定保留条目");
    }
    static void writable(EvaluationPeriod p,EvaluationStudent s,boolean submissionWindow) {
        require(!p.isArchived(),"归档周期禁止修改"); require(!s.isGraduatedFrozen(),"毕业冻结学生禁止修改");
        require(p.getClassName().equals(s.getClassName()),"学生班级与周期不匹配");
        if(submissionWindow) {
            require(p.isAcceptingWrites(Instant.now()),"申报通道未开放或已关闭");
        }
    }
    private void resetReview(EvaluationSubmission row) {
        row.setStatus(ReviewStatus.PENDING);row.setApprovedScore(null);row.setRejectionReason(null);
        row.setDuplicateOfId(null);row.setReviewerId(null);row.setReviewedAt(null);row.setUpdatedAt(Instant.now());
    }
    private void changed(EvaluationSubmission row) { events.publishEvent(new EvaluationChangedEvent(row.getPeriodId(),row.getStudentId(),EvaluationChangedEvent.Kind.STUDENT_CHANGED)); }
    private void closed(EvaluationPeriod p) { events.publishEvent(new EvaluationChangedEvent(p.getId(),null,EvaluationChangedEvent.Kind.PERIOD_CLOSED)); }
    private EvaluationStudent student(Long id) { return students.findById(id).orElseThrow(()->BizException.notFound("学生")); }
    private EvaluationPeriod lockedPeriod(Long id) { return periods.lockById(id).orElseThrow(()->BizException.notFound("周期")); }
    private EvaluationPeriod period(Long id) { return periods.findById(id).orElseThrow(()->BizException.notFound("周期")); }
    private EvaluationSubmission submission(Long id) { return submissions.findById(id).orElseThrow(()->BizException.notFound("申报")); }
    private static String text(String value,int max,String name) { require(value!=null && !value.isBlank(),name+"不能为空"); return optional(value.trim(),max,name); }
    private static String optional(String value,int max,String name) { require(value==null || value.length()<=max,name+"超出长度限制"); return value; }
    private static void require(boolean condition,String message) { if(!condition) throw BizException.badRequest(message); }
}
