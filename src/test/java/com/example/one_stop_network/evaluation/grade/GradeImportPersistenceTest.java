package com.example.one_stop_network.evaluation.grade;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.evaluation.grade.api.ManualGradeRequest;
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

    @Test void manualEntryCreatesParsedBatchAndConfirms() {
        String suffix = UUID.randomUUID().toString();
        var user = new User();
        user.setUsername("grade-manual-" + suffix);
        user.setPassword("test-only");
        user.setDisplayName("手动录入测试");
        user.setAuthorities("ROLE_ADMIN");
        user = users.saveAndFlush(user);
        when(currentUser.requireCurrentUser()).thenReturn(
                new CurrentUser(user.getId(), user.getUsername(), user.getDisplayName(), Set.of("ROLE_ADMIN")));
        String className = "M-" + suffix;
        var student = submissions.saveStudent(null, new StudentInput(user.getId(), "M-" + suffix, className, false));
        String number = student.getStudentNumber();

        var request = new ManualGradeRequest("2026-2027", className, "第一学期", List.of(
                new ManualGradeRequest.Row(number, "手动录入测试", "C1", "高等数学", "4", "90", ""),
                new ManualGradeRequest.Row(number, "手动录入测试", "C2", "大学英语", "3", "优秀", ""),
                new ManualGradeRequest.Row(number, "手动录入测试", "C3", "大学物理", "3", "缺考", "缓考"),
                new ManualGradeRequest.Row(number, "手动录入测试", "C4", "大学化学", "0", "88", ""),
                // 整行留空应被忽略，不计入数据行
                new ManualGradeRequest.Row("", "", "", "", "", "", "")
        ));

        var detail = service.manual(request);
        assertEquals(4, detail.importView().totalRows());
        assertEquals(3, detail.importView().validRows());
        assertEquals(1, detail.importView().errorRows());
        assertEquals(0, detail.importView().unknownStudents());
        assertTrue(detail.importView().originalFilename().startsWith("手动录入"));
        assertEquals(1, detail.students().size());
        var summary = detail.students().get(0);
        assertEquals(student.getId(), summary.matchedStudentId());
        // 90×4 + 95×3 + 60×3 = 825，总学分 10 → 82.5 分；(4.0×4 + 4.5×3 + 1.0×3)/10 = 3.25
        assertEquals(new BigDecimal("82.5000"), summary.weightedAverage());
        assertEquals(new BigDecimal("3.2500"), summary.weightedGpa());
        assertEquals(new BigDecimal("37.1250"), summary.academicScore());
        assertEquals(1, detail.errors().size());

        var confirmed = service.confirm(detail.importView().id());
        assertEquals("CONFIRMED", confirmed.importView().status().name());

        var actions = audits.findAll().stream().map(a -> a.getAction()).toList();
        assertTrue(actions.contains("GRADE_IMPORTED"));
    }

    @Test void manualEntryRejectsEmptyRows() {
        String suffix = UUID.randomUUID().toString();
        var user = new User();
        user.setUsername("grade-manual-empty-" + suffix);
        user.setPassword("test-only");
        user.setDisplayName("手动录入空行测试");
        user.setAuthorities("ROLE_ADMIN");
        user = users.saveAndFlush(user);
        when(currentUser.requireCurrentUser()).thenReturn(
                new CurrentUser(user.getId(), user.getUsername(), user.getDisplayName(), Set.of("ROLE_ADMIN")));
        String className = "E-" + suffix;
        submissions.saveStudent(null, new StudentInput(user.getId(), "E-" + suffix, className, false));

        var request = new ManualGradeRequest("2026-2027", className, "全学年",
                List.of(new ManualGradeRequest.Row("", "", "", "", "", "", "")));
        var error = assertThrows(com.example.one_stop_network.common.exception.BizException.class,
                () -> service.manual(request));
        assertTrue(error.getMessage().contains("至少录入一条成绩"));
    }

    @Test void duplicateImportContentInSameScopeAndTermIsRejected() {
        String suffix = UUID.randomUUID().toString();
        var user = new User();
        user.setUsername("grade-dup-" + suffix);
        user.setPassword("test-only");
        user.setDisplayName("查重测试");
        user.setAuthorities("ROLE_ADMIN");
        user = users.saveAndFlush(user);
        when(currentUser.requireCurrentUser()).thenReturn(
                new CurrentUser(user.getId(), user.getUsername(), user.getDisplayName(), Set.of("ROLE_ADMIN")));
        String className = "D-" + suffix;
        var student = submissions.saveStudent(null, new StudentInput(user.getId(), "D-" + suffix, className, false));
        String number = student.getStudentNumber();

        var request = new ManualGradeRequest("2026-2027", className, "第一学期", List.of(
                new ManualGradeRequest.Row(number, "查重测试", "C1", "高等数学", "4", "90", ""),
                new ManualGradeRequest.Row(number, "查重测试", "C2", "大学英语", "3", "优秀", "")
        ));
        var first = service.manual(request);
        assertEquals("PARSED", first.importView().status().name());

        // 内容完全相同（含 优秀 与 95.00 视为同一成绩）→ 拒绝，不再产生新批次
        var duplicateRequest = new ManualGradeRequest("2026-2027", className, "第一学期", List.of(
                new ManualGradeRequest.Row(number, "查重测试", "C1", "高等数学", "4", "90", ""),
                new ManualGradeRequest.Row(number, "查重测试", "C2", "大学英语", "3", "95", "")
        ));
        var duplicate = assertThrows(com.example.one_stop_network.common.exception.BizException.class,
                () -> service.manual(duplicateRequest));
        assertTrue(duplicate.getMessage().contains("内容完全相同"));
        assertTrue(duplicate.getMessage().contains("#" + first.importView().id()));

        // 内容有更正（成绩变化）仍然允许，作为新的版本批次
        var corrected = new ManualGradeRequest("2026-2027", className, "第一学期", List.of(
                new ManualGradeRequest.Row(number, "查重测试", "C1", "高等数学", "4", "95", ""),
                new ManualGradeRequest.Row(number, "查重测试", "C2", "大学英语", "3", "优秀", "")
        ));
        var second = service.manual(corrected);
        assertNotEquals(first.importView().id(), second.importView().id());
    }
}
