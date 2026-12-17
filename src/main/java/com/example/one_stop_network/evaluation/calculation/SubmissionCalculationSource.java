package com.example.one_stop_network.evaluation.calculation;

import com.example.one_stop_network.evaluation.domain.*;
import com.example.one_stop_network.evaluation.grade.domain.EvaluationGradeImport;
import com.example.one_stop_network.evaluation.grade.domain.EvaluationStudentGrade;
import com.example.one_stop_network.evaluation.grade.domain.GradeImportStatus;
import com.example.one_stop_network.evaluation.grade.repository.EvaluationGradeImportRepository;
import com.example.one_stop_network.evaluation.grade.repository.EvaluationStudentGradeRepository;
import com.example.one_stop_network.evaluation.repository.*;
import org.springframework.stereotype.Component;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Component
public class SubmissionCalculationSource implements CalculationSource {
    private final EvaluationStudentRepository students;
    private final EvaluationPeriodRepository periods;
    private final EvaluationSubmissionRepository submissions;
    private final EvaluationAuditRepository audits;
    private final EvaluationGradeImportRepository gradeImports;
    private final EvaluationStudentGradeRepository studentGrades;
    public SubmissionCalculationSource(EvaluationStudentRepository students,EvaluationPeriodRepository periods,EvaluationSubmissionRepository submissions,EvaluationAuditRepository audits,
                                       EvaluationGradeImportRepository gradeImports,EvaluationStudentGradeRepository studentGrades) {
        this.students=students;this.periods=periods;this.submissions=submissions;this.audits=audits;
        this.gradeImports=gradeImports;this.studentGrades=studentGrades;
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
    /**
     * 智育“考试课程分”取自本学年/班级已确认的成绩批次（学期优先取周期口径，缺省全学年）。
     * 只按学生档案 ID 聚合，未匹配到档案的成绩行不参与计算。
     */
    @Override public Map<Long, BigDecimal> courseScores(Scope scope) {
        List<EvaluationPeriod> matches=periodsFor(scope);
        if(matches.isEmpty()) return Map.of();
        String term=matches.get(0).getTerm();
        List<EvaluationGradeImport> batches=confirmedImports(scope,term);
        if(batches.isEmpty()) return Map.of();
        Map<Long,BigDecimal> result=new HashMap<>();
        // 批次按上传时间倒序：同一学生只取最新已确认批次（覆盖更新），其他学生保留各自最新成绩。
        for(EvaluationGradeImport batch:batches) {
            for(EvaluationStudentGrade grade:studentGrades.findByImportIdOrderByStudentNumberAsc(batch.getId())) {
                if(grade.getMatchedStudentId()!=null && grade.getAcademicScore()!=null)
                    result.putIfAbsent(grade.getMatchedStudentId(),grade.getAcademicScore());
            }
        }
        return result;
    }
    private List<EvaluationGradeImport> confirmedImports(Scope scope,String term) {
        List<EvaluationGradeImport> rows=gradeImports.findActiveAllByTermAndStatus(scope.academicYear(),scope.classCode(),term,GradeImportStatus.CONFIRMED);
        if(rows.isEmpty() && term!=null && !"全学年".equals(term))
            rows=gradeImports.findActiveAllByTermAndStatus(scope.academicYear(),scope.classCode(),"全学年",GradeImportStatus.CONFIRMED);
        if(rows.isEmpty())
            rows=gradeImports.findActiveByScope(scope.academicYear(),scope.classCode()).stream()
                    .filter(g->g.getStatus()==GradeImportStatus.CONFIRMED).toList();
        return rows;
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
