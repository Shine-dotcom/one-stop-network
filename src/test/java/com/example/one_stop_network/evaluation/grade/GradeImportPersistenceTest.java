package com.example.one_stop_network.evaluation.grade;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.evaluation.grade.service.GradeImportService;
import com.example.one_stop_network.evaluation.grade.service.GradeTemplateWriter;
import com.example.one_stop_network.evaluation.repository.EvaluationAuditRepository;
import com.example.one_stop_network.evaluation.submission.EvaluationSubmissionService;
import com.example.one_stop_network.evaluation.submission.EvaluationSubmissionService.StudentInput;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@SpringBootTest
@Transactional
class GradeImportPersistenceTest {
    @Autowired GradeImportService service;
    @Autowired EvaluationSubmissionService submissions;
    @Autowired EvaluationAuditRepository audits;
    @Autowired UserRepository users;
    @MockitoBean CurrentUserResolver currentUser;

    @Test void uploadsComputesGpaAndConfirmsBatch() throws Exception {
        String suffix = UUID.randomUUID().toString();
        var user = new User();
        user.setUsername("grade-test-" + suffix);
        user.setPassword("test-only");
        user.setDisplayName("成绩导入测试");
        user.setAuthorities("ROLE_ADMIN");
        user = users.saveAndFlush(user);
        when(currentUser.requireCurrentUser()).thenReturn(
                new CurrentUser(user.getId(), user.getUsername(), user.getDisplayName(), Set.of("ROLE_ADMIN")));
        String className = "G-" + suffix;
        var student = submissions.saveStudent(null, new StudentInput(user.getId(), "G-" + suffix, className, false));

        List<List<String>> rows = List.of(
                List.of("学号", "姓名", "课程代码", "课程", "学分", "成绩", "备注"),
                List.of(student.getStudentNumber(), "成绩导入测试", "C1", "高等数学", "4", "90", ""),
                List.of(student.getStudentNumber(), "成绩导入测试", "C2", "大学英语", "3", "80", ""),
                List.of(student.getStudentNumber(), "成绩导入测试", "C3", "大学物理", "3", "abc", "")
        );
        var file = new MockMultipartFile("file", "grades.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                GradeTemplateWriter.workbook(rows));

        var detail = service.upload("2026-2027", className, "第一学期", file);
        assertEquals(3, detail.importView().totalRows());
        assertEquals(2, detail.importView().validRows());
        assertEquals(1, detail.importView().errorRows());
        assertEquals(0, detail.importView().unknownStudents());
        assertEquals(1, detail.students().size());
        var summary = detail.students().get(0);
        assertEquals(student.getId(), summary.matchedStudentId());
        assertEquals(new BigDecimal("85.7143"), summary.weightedAverage());
        assertEquals(new BigDecimal("3.5714"), summary.weightedGpa());
        assertEquals(new BigDecimal("38.5714"), summary.academicScore());

        var confirmed = service.confirm(detail.importView().id());
        assertEquals("CONFIRMED", confirmed.importView().status().name());
        var precheck = service.precheck("2026-2027", className, "第一学期");
        assertTrue(precheck.hasConfirmedImport());
        assertEquals(1, precheck.studentCount());

        var actions = audits.findAll().stream().map(a -> a.getAction()).toList();
        assertTrue(actions.contains("GRADE_IMPORTED"));
        assertTrue(actions.contains("GRADE_CONFIRMED"));
    }
}
