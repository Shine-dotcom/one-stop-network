package com.example.one_stop_network.evaluation.calculation;

import com.example.one_stop_network.evaluation.domain.EvaluationPeriod;
import com.example.one_stop_network.evaluation.grade.domain.EvaluationGradeImport;
import com.example.one_stop_network.evaluation.grade.domain.EvaluationStudentGrade;
import com.example.one_stop_network.evaluation.grade.domain.GradeImportStatus;
import com.example.one_stop_network.evaluation.grade.repository.EvaluationGradeImportRepository;
import com.example.one_stop_network.evaluation.grade.repository.EvaluationStudentGradeRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationAuditRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationPeriodRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationSubmissionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SubmissionCalculationSourceTest {
    EvaluationStudentRepository students = mock(EvaluationStudentRepository.class);
    EvaluationPeriodRepository periods = mock(EvaluationPeriodRepository.class);
    EvaluationSubmissionRepository submissions = mock(EvaluationSubmissionRepository.class);
    EvaluationAuditRepository audits = mock(EvaluationAuditRepository.class);
    EvaluationGradeImportRepository gradeImports = mock(EvaluationGradeImportRepository.class);
    EvaluationStudentGradeRepository studentGrades = mock(EvaluationStudentGradeRepository.class);

    SubmissionCalculationSource source = new SubmissionCalculationSource(students, periods, submissions,
            audits, gradeImports, studentGrades);

    private static EvaluationGradeImport batch(long id) {
        EvaluationGradeImport batch = new EvaluationGradeImport();
        ReflectionTestUtils.setField(batch, "id", id);
        batch.setStatus(GradeImportStatus.CONFIRMED);
        return batch;
    }

    private static EvaluationStudentGrade grade(long importId, long studentId, String academicScore) {
        EvaluationStudentGrade grade = new EvaluationStudentGrade();
        grade.setImportId(importId);
        grade.setMatchedStudentId(studentId);
        grade.setAcademicScore(new BigDecimal(academicScore));
        return grade;
    }

    @Test void latestConfirmedBatchPerStudentOverridesOlderGradesWhileKeepingOthers() {
        EvaluationPeriod period = new EvaluationPeriod();
        period.setAcademicYear("2026-2027");
        period.setClassName("24产6");
        period.setTerm("第一学期");
        when(periods.findAll()).thenReturn(List.of(period));

        EvaluationGradeImport newer = batch(2L);
        EvaluationGradeImport older = batch(1L);
        when(gradeImports.findActiveAllByTermAndStatus("2026-2027", "24产6", "第一学期",
                GradeImportStatus.CONFIRMED)).thenReturn(List.of(newer, older));
        when(studentGrades.findByImportIdOrderByStudentNumberAsc(2L))
                .thenReturn(List.of(grade(2L, 101L, "77.5")));
        when(studentGrades.findByImportIdOrderByStudentNumberAsc(1L))
                .thenReturn(List.of(grade(1L, 101L, "60"), grade(1L, 102L, "80")));

        Map<Long, BigDecimal> scores = source.courseScores(new CalculationSource.Scope("2026-2027", "24产6"));

        // 101 在较新批次里出现 → 用新成绩覆盖；102 只在旧批次里 → 保留旧成绩
        assertEquals(new BigDecimal("77.5"), scores.get(101L));
        assertEquals(new BigDecimal("80"), scores.get(102L));
        assertEquals(2, scores.size());
    }
}
