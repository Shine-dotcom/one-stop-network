package com.example.one_stop_network.evaluation.grade;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.EvaluationAuditService;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.grade.api.ManualGradeRequest;
import com.example.one_stop_network.evaluation.grade.domain.EvaluationCourseGrade;
import com.example.one_stop_network.evaluation.grade.domain.EvaluationGradeImport;
import com.example.one_stop_network.evaluation.grade.domain.GradeImportStatus;
import com.example.one_stop_network.evaluation.grade.repository.EvaluationCourseGradeRepository;
import com.example.one_stop_network.evaluation.grade.repository.EvaluationGradeImportRepository;
import com.example.one_stop_network.evaluation.grade.repository.EvaluationStudentGradeRepository;
import com.example.one_stop_network.evaluation.grade.service.GradeImportService;
import com.example.one_stop_network.evaluation.repository.EvaluationAuditRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class GradeImportServiceDuplicateTest {
    EvaluationGradeImportRepository imports = mock(EvaluationGradeImportRepository.class);
    EvaluationCourseGradeRepository courseGrades = mock(EvaluationCourseGradeRepository.class);
    EvaluationStudentGradeRepository studentGrades = mock(EvaluationStudentGradeRepository.class);
    EvaluationStudentRepository students = mock(EvaluationStudentRepository.class);
    EvaluationAuditRepository audits = mock(EvaluationAuditRepository.class);
    EvaluationAccess access = mock(EvaluationAccess.class);
    EvaluationAuditService auditLog = mock(EvaluationAuditService.class);
    GradeImportService service = new GradeImportService(imports, courseGrades, studentGrades, students,
            audits, access, auditLog);

    private static EvaluationCourseGrade course(String number, String code, String name, String credit, String score) {
        EvaluationCourseGrade row = new EvaluationCourseGrade();
        row.setStudentNumber(number);
        row.setCourseCode(code);
        row.setCourseName(name);
        row.setCredit(new BigDecimal(credit));
        row.setScore(new BigDecimal(score));
        row.setIncluded(true);
        return row;
    }

    private static ManualGradeRequest.Row row(String number, String code, String name, String credit, String score) {
        return new ManualGradeRequest.Row(number, "查重测试", code, name, credit, score, "");
    }

    private static EvaluationStudent student(String number, String className) {
        EvaluationStudent student = new EvaluationStudent();
        student.setStudentNumber(number);
        student.setClassName(className);
        return student;
    }

    @Test void rejectsSameContentEvenWhenWordScoreDiffersFromNumericScore() {
        String className = "查重班";
        when(students.findByClassName(className)).thenReturn(List.of(student("S1", className)));
        var existing = new EvaluationGradeImport();
        existing.setAcademicYear("2026-2027");
        existing.setClassName(className);
        existing.setTerm("第一学期");
        existing.setStatus(GradeImportStatus.CONFIRMED);
        when(imports.findActiveByScope("2026-2027", className)).thenReturn(List.of(existing));
        when(courseGrades.findByImportIdOrderByRowNumberAsc(null)).thenReturn(List.of(
                course("S1", "C1", "高等数学", "4", "90"),
                course("S1", "C2", "大学英语", "3", "95")));

        // 第二次把“优秀”改成 95 再导入：折算后成绩相同，仍应判定为重复
        var request = new ManualGradeRequest("2026-2027", className, "第一学期", List.of(
                row("S1", "C1", "高等数学", "4", "90"),
                row("S1", "C2", "大学英语", "3", "优秀")));

        var error = assertThrows(BizException.class, () -> service.manual(request));

        assertTrue(error.getMessage().contains("内容完全相同"));
        verify(imports, never()).save(any());
    }

    @Test void allowsCorrectedContentAsNewVersion() {
        String className = "更正班";
        when(students.findByClassName(className)).thenReturn(List.of(student("S1", className)));
        var existing = new EvaluationGradeImport();
        existing.setAcademicYear("2026-2027");
        existing.setClassName(className);
        existing.setTerm("第一学期");
        existing.setStatus(GradeImportStatus.CONFIRMED);
        when(imports.findActiveByScope("2026-2027", className)).thenReturn(List.of(existing));
        when(courseGrades.findByImportIdOrderByRowNumberAsc(null)).thenReturn(List.of(
                course("S1", "C1", "高等数学", "4", "90")));
        // 让后续落库流程可继续：给新批次补一个 id，并让详情查询能取回它
        AtomicReference<EvaluationGradeImport> saved = new AtomicReference<>();
        when(imports.save(any())).thenAnswer(invocation -> {
            EvaluationGradeImport batch = invocation.getArgument(0);
            if (batch.getId() == null) ReflectionTestUtils.setField(batch, "id", 99L);
            saved.set(batch);
            return batch;
        });
        when(imports.findById(anyLong())).thenAnswer(invocation -> Optional.ofNullable(saved.get()));
        when(courseGrades.findByImportIdOrderByRowNumberAsc(99L)).thenReturn(List.of());
        when(studentGrades.findByImportIdOrderByStudentNumberAsc(99L)).thenReturn(List.of());
        when(access.current()).thenReturn(new CurrentUser(1L, "admin", "管理员", Set.of("ROLE_ADMIN")));

        var request = new ManualGradeRequest("2026-2027", className, "第一学期", List.of(
                row("S1", "C1", "高等数学", "4", "95")));

        // 内容不同 → 不因查重被拒，会进入正常保存流程；这里只验证没有抛“重复”异常
        assertDoesNotThrow(() -> service.manual(request));
        verify(imports, atLeastOnce()).save(any());
    }

    @Test void invalidStudentRowsAreReportedAndSkippedWhileValidRowsImport() {
        String className = "校验班";
        when(students.findByClassName(className)).thenReturn(List.of(student("S1", className)));
        when(students.findByStudentNumber("S1")).thenReturn(Optional.of(student("S1", className)));
        when(imports.findActiveByScope("2026-2027", className)).thenReturn(List.of());

        AtomicReference<EvaluationGradeImport> saved = new AtomicReference<>();
        AtomicReference<List<EvaluationCourseGrade>> savedCourses = new AtomicReference<>();
        AtomicReference<List<com.example.one_stop_network.evaluation.grade.domain.EvaluationStudentGrade>> savedSummaries =
                new AtomicReference<>();
        when(imports.save(any())).thenAnswer(invocation -> {
            EvaluationGradeImport batch = invocation.getArgument(0);
            if (batch.getId() == null) ReflectionTestUtils.setField(batch, "id", 77L);
            saved.set(batch);
            return batch;
        });
        when(imports.findById(anyLong())).thenAnswer(invocation -> Optional.ofNullable(saved.get()));
        when(courseGrades.saveAll(any())).thenAnswer(invocation -> {
            savedCourses.set(invocation.getArgument(0));
            return invocation.getArgument(0);
        });
        when(studentGrades.saveAll(any())).thenAnswer(invocation -> {
            savedSummaries.set(invocation.getArgument(0));
            return invocation.getArgument(0);
        });
        when(courseGrades.findByImportIdOrderByRowNumberAsc(77L)).thenAnswer(invocation -> savedCourses.get());
        when(studentGrades.findByImportIdOrderByStudentNumberAsc(77L)).thenAnswer(invocation -> savedSummaries.get());
        when(access.current()).thenReturn(new CurrentUser(1L, "admin", "管理员", Set.of("ROLE_ADMIN")));

        var request = new ManualGradeRequest("2026-2027", className, "第一学期", List.of(
                row("S1", "C1", "高等数学", "4", "90"),
                row("S-UNKNOWN", "C2", "大学英语", "3", "85")));

        var detail = service.manual(request);

        assertEquals(1, detail.importView().validRows());
        assertEquals(1, detail.importView().errorRows());
        assertEquals(1, detail.students().size());
        assertEquals("S1", detail.students().get(0).studentNumber());
        assertEquals(1, detail.errors().size());
        assertEquals(3, detail.errors().get(0).rowNumber());
        assertTrue(detail.errors().get(0).error().contains("学号不在该班级学生档案中：S-UNKNOWN"));
        // 无效学号的行不会进入学生汇总
        assertEquals(1, savedSummaries.get().size());
    }
}
