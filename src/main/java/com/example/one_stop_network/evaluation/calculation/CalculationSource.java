package com.example.one_stop_network.evaluation.calculation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Boundary implemented by the submission domain; only approved, current records are returned. */
public interface CalculationSource {
    enum Category { MORAL, ACADEMIC, PHYSICAL, AESTHETIC, LABOR }
    record Scope(String academicYear, String classCode) { }
    record Student(Long studentId, String studentNumber, boolean graduatedFrozen) {
        public Student(Long studentId, boolean graduatedFrozen) { this(studentId, studentId.toString(), graduatedFrozen); }
    }
    record ApprovedRecord(Long recordId, Category category, BigDecimal score) { }
    record ChangedStudent(Scope scope, Long studentId) { }
    List<Scope> scopes(String academicYear);
    default void requireWritable(Scope scope) { }
    default void lockWritable(Scope scope) { requireWritable(scope); }
    List<Student> students(Scope scope);
    List<ApprovedRecord> approvedRecords(Scope scope, Long studentId);
    /**
     * 智育“考试课程分”：来自该学年/班级已确认的成绩导入批次（加权平均分 × 45%），
     * 按学生档案 ID 汇总；没有确认批次时返回空 Map，计算按 0 处理。
     */
    default Map<Long, BigDecimal> courseScores(Scope scope) { return Map.of(); }
    /** Inclusive start, exclusive end; includes approval withdrawal and score changes. */
    Set<ChangedStudent> changedStudents(Instant startInclusive, Instant endExclusive);
    /** 未完结（待审核/退回）申报记录数，用于通道关闭触发前的完整性校验。 */
    default long pendingCount(Scope scope) { return 0; }
    /** 学生在本范围内最近一次审核人，用于复议对照记录；无审核记录时为空。 */
    default Optional<Long> lastReviewerId(Scope scope, Long studentId) { return Optional.empty(); }
}
