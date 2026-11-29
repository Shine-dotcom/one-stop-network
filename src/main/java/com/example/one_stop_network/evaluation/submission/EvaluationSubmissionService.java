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
import java.time.Instant;
import java.util.*;

@Service
@Transactional
public class EvaluationSubmissionService {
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
    public record PeriodInput(String academicYear, String className, Instant openAt, Instant closeAt, boolean enabled) {}
    public record SubmissionInput(Long studentId, Long periodId, EvaluationCategory category, String title, String description) {}
    public record ReviewInput(ReviewStatus status, BigDecimal approvedScore, String rejectionReason) {}
    public record BatchReviewInput(List<Long> ids, ReviewInput review) {}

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
    public EvaluationPeriod savePeriod(Long id, PeriodInput in) {
        access.requireAdmin(); require(in!=null,"缺少周期参数");
        require(in.openAt()!=null && in.closeAt()!=null && in.openAt().isBefore(in.closeAt()),"开放时间必须早于关闭时间");
        EvaluationPeriod p = id == null ? new EvaluationPeriod() : lockedPeriod(id);
        require(!p.isArchived(),"归档周期禁止修改");
        if (id != null) require(Objects.equals(p.getAcademicYear(),in.academicYear()) && Objects.equals(p.getClassName(),in.className()),"周期学年和班级不可更改");
        require(periods.findAll().stream().noneMatch(other->!Objects.equals(other.getId(),id) && Objects.equals(other.getAcademicYear(),in.academicYear()) && Objects.equals(other.getClassName(),in.className())),"该学年班级的周期已经存在");
        boolean wasEnabled=p.isEnabled();
        p.setAcademicYear(text(in.academicYear(),32,"学年")); p.setClassName(text(in.className(),128,"班级"));
        p.setOpenAt(in.openAt()); p.setCloseAt(in.closeAt()); p.setEnabled(in.enabled()); periods.save(p);
        log(null,null,p.getId(),"PERIOD_SAVED","周期设置保存");
        if (wasEnabled && !p.isEnabled()) closed(p); return p;
    }
    public EvaluationPeriod archive(Long id) {
        access.requireAdmin(); var p=lockedPeriod(id); require(!p.isArchived(),"周期已归档");
        p.setArchived(true); p.setEnabled(false); periods.save(p); log(null,null,id,"PERIOD_ARCHIVED","周期归档"); events.publishEvent(new EvaluationChangedEvent(id,null,EvaluationChangedEvent.Kind.PERIOD_ARCHIVED)); return p;
    }
    @Transactional(readOnly=true)
    public List<EvaluationPeriod> listPeriods() {
        if(access.reviewer()) return periods.findAll();
        var s=students.findByUserId(access.current().id()).orElseThrow(()->BizException.notFound("学生资料"));
        return periods.findAll().stream().filter(p->p.getClassName().equals(s.getClassName())).toList();
    }
    public EvaluationSubmission saveSubmission(Long id, SubmissionInput in) {
        require(in!=null && in.studentId()!=null && in.periodId()!=null && in.category()!=null,"学生、周期和类别必填");
        var s=student(in.studentId()); if(id==null || !access.reviewer()) access.requireOwnerOrAdmin(s.getUserId());
        var p=lockedPeriod(in.periodId()); writable(p,s,true);
        EvaluationSubmission row = id == null ? new EvaluationSubmission() : requireWritableSubmission(id);
        if(id!=null) require(row.getStudentId().equals(in.studentId()) && row.getPeriodId().equals(in.periodId()),"申报归属不可更改");
        row.setStudentId(s.getId()); row.setPeriodId(p.getId()); row.setCategory(in.category());
        row.setTitle(text(in.title(),255,"标题")); row.setDescription(optional(in.description(),4000,"说明"));
        resetReview(row); submissions.save(row); audit(row.getId(),"SAVED","最后保存覆盖原内容，审核重置"); changed(row); return row;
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
        row.setStatus(in.status()); row.setApprovedScore(in.status()==ReviewStatus.APPROVED ? in.approvedScore() : null);
        row.setRejectionReason(optional(in.rejectionReason(),1000,"审核理由"));
        row.setReviewerId(access.current().id()); row.setReviewedAt(Instant.now()); row.setUpdatedAt(Instant.now());
        submissions.save(row); audit(id,"REVIEWED",in.status()+" score="+row.getApprovedScore()+" reason="+row.getRejectionReason()); changed(row); return row;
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
    private void log(Long submissionId,Long studentId,Long periodId,String action,String detail) {
        var a=new EvaluationAudit(); a.setSubmissionId(submissionId);a.setStudentId(studentId);a.setPeriodId(periodId);
        a.setActorUserId(access.current().id());a.setAction(action);a.setDetail(detail);a.setCreatedAt(Instant.now());audits.save(a);
    }
    static void validateReview(ReviewInput in) {
        require(in!=null && in.status()!=null,"审核状态必填");
        if(in.status()==ReviewStatus.APPROVED) {
            require(in.approvedScore()!=null,"通过审核必须填写人工分数");
            require(in.approvedScore().scale()<=4 && in.approvedScore().abs().compareTo(new BigDecimal("99999999.9999"))<=0,"分数最多8位整数和4位小数");
        } else require(in.approvedScore()==null,"非通过状态不得填写有效分数");
        if(in.status()==ReviewStatus.REJECTED || in.status()==ReviewStatus.DUPLICATE) text(in.rejectionReason(),1000,"拒绝或重复理由");
    }
    static void writable(EvaluationPeriod p,EvaluationStudent s,boolean submissionWindow) {
        require(!p.isArchived(),"归档周期禁止修改"); require(!s.isGraduatedFrozen(),"毕业冻结学生禁止修改");
        require(p.getClassName().equals(s.getClassName()),"学生班级与周期不匹配");
        if(submissionWindow) {
            Instant now=Instant.now(); require(p.isEnabled() && !now.isBefore(p.getOpenAt()) && now.isBefore(p.getCloseAt()),"申报通道未开放");
        }
    }
    private void resetReview(EvaluationSubmission row) {
        row.setStatus(ReviewStatus.PENDING);row.setApprovedScore(null);row.setRejectionReason(null);row.setReviewerId(null);row.setReviewedAt(null);row.setUpdatedAt(Instant.now());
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
