package com.example.one_stop_network.evaluation.calculation;

import com.example.one_stop_network.evaluation.domain.*;
import com.example.one_stop_network.evaluation.repository.*;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.*;

@Component
public class SubmissionCalculationSource implements CalculationSource {
    private final EvaluationStudentRepository students;
    private final EvaluationPeriodRepository periods;
    private final EvaluationSubmissionRepository submissions;
    private final EvaluationAuditRepository audits;
    public SubmissionCalculationSource(EvaluationStudentRepository students,EvaluationPeriodRepository periods,EvaluationSubmissionRepository submissions,EvaluationAuditRepository audits) {
        this.students=students;this.periods=periods;this.submissions=submissions;this.audits=audits;
    }
    public Scope scope(Long periodId) {
        EvaluationPeriod p=periods.findById(periodId).orElseThrow(()->new IllegalArgumentException("Unknown evaluation period"));
        return new Scope(p.getAcademicYear(),p.getClassName());
    }
    public boolean archived(Long periodId) { return periods.findById(periodId).map(EvaluationPeriod::isArchived).orElse(true); }
    private List<EvaluationPeriod> periodsFor(Scope scope) {
        return periods.findAll().stream().filter(p->Objects.equals(p.getAcademicYear(),scope.academicYear()) && Objects.equals(p.getClassName(),scope.classCode())).toList();
    }
    @Override public void requireWritable(Scope scope) {
        List<EvaluationPeriod> matches=periodsFor(scope);
        if(matches.isEmpty()) throw com.example.one_stop_network.common.exception.BizException.badRequest("学年班级综测周期不存在");
        if(matches.stream().anyMatch(EvaluationPeriod::isArchived)) throw com.example.one_stop_network.common.exception.BizException.badRequest("已归档成绩不允许重算");
    }
    @Override public void lockWritable(Scope scope) {
        List<Long> ids=periodsFor(scope).stream().map(EvaluationPeriod::getId).sorted().toList();
        if(ids.isEmpty()) throw com.example.one_stop_network.common.exception.BizException.badRequest("学年班级综测周期不存在");
        for(Long id:ids) {
            EvaluationPeriod p=periods.lockById(id).orElseThrow(()->com.example.one_stop_network.common.exception.BizException.badRequest("综测周期不存在"));
            if(p.isArchived()) throw com.example.one_stop_network.common.exception.BizException.badRequest("已归档成绩不允许重算");
        }
    }
    @Override public List<Scope> scopes(String year) {
        return periods.findAll().stream().filter(p->Objects.equals(year,p.getAcademicYear())).map(p->new Scope(p.getAcademicYear(),p.getClassName())).distinct().toList();
    }
    @Override public List<Student> students(Scope scope) {
        return students.findByClassName(scope.classCode()).stream().map(s->new Student(s.getId(),s.getStudentNumber(),s.isGraduatedFrozen())).toList();
    }
    @Override public List<ApprovedRecord> approvedRecords(Scope scope,Long studentId) {
        return periodsFor(scope).stream()
                .flatMap(p->submissions.findActiveByPeriodIdAndStudentIdAndStatus(p.getId(),studentId,ReviewStatus.APPROVED).stream())
                .map(r->new ApprovedRecord(r.getId(),r.getCategory()==EvaluationCategory.PHYSICAL_MENTAL?Category.PHYSICAL:Category.valueOf(r.getCategory().name()),r.getApprovedScore())).toList();
    }
    @Override public Set<ChangedStudent> changedStudents(Instant start,Instant end) {
        Set<ChangedStudent> result=new HashSet<>();
        for(EvaluationAudit a:audits.findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(start,end))
            if(a.getStudentId()!=null && a.getPeriodId()!=null && !archived(a.getPeriodId())) result.add(new ChangedStudent(scope(a.getPeriodId()),a.getStudentId()));
        return result;
    }
    /** 待审核、审核中与退回补充均为未完结记录，阻断或按不计分口径处理由调用方策略决定。 */
    @Override public long pendingCount(Scope scope) {
        return periodsFor(scope).stream().mapToLong(p->submissions.findActiveByPeriodId(p.getId()).stream()
                .filter(s->s.getStatus()==ReviewStatus.PENDING||s.getStatus()==ReviewStatus.IN_REVIEW
                        ||s.getStatus()==ReviewStatus.RETURNED).count()).sum();
    }
    @Override public Optional<Long> lastReviewerId(Scope scope,Long studentId) {
        Long reviewer=null;
        for(EvaluationPeriod p:periodsFor(scope))
            for(EvaluationSubmission s:submissions.findActiveByPeriodIdAndStudentId(p.getId(),studentId))
                for(EvaluationAudit a:audits.findBySubmissionIdOrderByCreatedAtAsc(s.getId()))
                    if("REVIEWED".equals(a.getAction()) && a.getActorUserId()!=null) reviewer=a.getActorUserId();
        return Optional.ofNullable(reviewer);
    }
}
