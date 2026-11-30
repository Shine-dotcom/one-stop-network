package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.AuditEntry;
import com.example.one_stop_network.evaluation.audit.AuditOperation;
import com.example.one_stop_network.evaluation.audit.EvaluationAuditService;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationSubmissionRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 网页端手动新增学生的约束：
 * - 与导入同一套校验（必填、学号格式、字典项、学号唯一）；
 * - 一次创建账号 + 档案 + 默认角色；
 * - 编辑不允许改学号，已有申报不允许改班级，冻结档案不可编辑；
 * - 仅管理员可用。
 */
class StudentManualServiceTest {

    @Test void createMakesAccountProfileAndDefaultRoleInOneAction() {
        var harness = new Harness(adminAccess());
        when(harness.students.findByStudentNumber("2026990001")).thenReturn(Optional.empty());
        when(harness.users.findByUsername("2026990001")).thenReturn(Optional.empty());

        var view = harness.service.create(input());

        assertEquals("2026990001", view.studentNumber());
        assertEquals("测试学生", view.studentName());
        assertEquals("数字技术应用产业学院", view.college());
        assertEquals("计算机科学与技术", view.major());
        assertEquals("计科2026级1班", view.className());
        assertEquals(2026, view.enrollmentYear());
        assertEquals("13800001111", view.phone());
        assertTrue(view.rosterActive());

        var userCaptor = ArgumentCaptor.forClass(User.class);
        verify(harness.users).save(userCaptor.capture());
        assertEquals("2026990001", userCaptor.getValue().getUsername());
        assertEquals("ROLE_STUDENT", userCaptor.getValue().getAuthorities());
        assertTrue(userCaptor.getValue().getEnabled());

        var studentCaptor = ArgumentCaptor.forClass(EvaluationStudent.class);
        verify(harness.students).save(studentCaptor.capture());
        assertEquals("2026990001", studentCaptor.getValue().getStudentNumber());
        verify(harness.roleService).initializeDefaultPermissions(any(EvaluationStudent.class));

        var audit = harness.capturedAudit();
        assertEquals(AuditOperation.CREATE_STUDENT, audit.getOperation());
        assertEquals("管理员在网页端手动新增学生", audit.getReason());
        assertTrue(audit.getAfterSnapshot().contains("2026990001"), audit.getAfterSnapshot());
    }

    @Test void rejectsDuplicateStudentNumberAndOccupiedUsername() {
        var harness = new Harness(adminAccess());
        when(harness.students.findByStudentNumber(anyString()))
                .thenReturn(Optional.of(new EvaluationStudent()));
        var duplicate = assertThrows(BizException.class, () -> harness.service.create(input()));
        assertEquals(409, duplicate.getCode());
        assertTrue(duplicate.getMessage().contains("学号已存在"), duplicate.getMessage());
        verify(harness.users, never()).save(any());

        reset(harness.students);
        when(harness.students.findByStudentNumber(anyString())).thenReturn(Optional.empty());
        when(harness.users.findByUsername(anyString())).thenReturn(Optional.of(new User()));
        var occupied = assertThrows(BizException.class, () -> harness.service.create(input()));
        assertEquals(409, occupied.getCode());
        assertTrue(occupied.getMessage().contains("已被其他账号占用"), occupied.getMessage());
    }

    @Test void rejectsMissingRequiredFieldsAndUnknownClass() {
        var harness = new Harness(adminAccess());
        var missing = assertThrows(BizException.class, () -> harness.service.create(
                new StudentManualService.ManualInput("", "", "", "", "", "", null, "123", null)));
        assertTrue(missing.getMessage().contains("学号不能为空"), missing.getMessage());
        assertTrue(missing.getMessage().contains("姓名不能为空"), missing.getMessage());
        assertTrue(missing.getMessage().contains("入学年份不能为空"), missing.getMessage());
        assertTrue(missing.getMessage().contains("联系电话格式不正确"), missing.getMessage());

        var unknownClass = assertThrows(BizException.class, () -> harness.service.create(
                new StudentManualService.ManualInput("2026990002", "李四", "女", "数字技术应用产业学院",
                        "计算机科学与技术", "不存在的班级", 2026, null, null)));
        assertEquals(400, unknownClass.getCode());
        assertTrue(unknownClass.getMessage().contains("班级不存在：不存在的班级"), unknownClass.getMessage());
        verify(harness.users, never()).save(any());
    }

    @Test void editKeepsStudentNumberAndBlocksClassChangeWithSubmissions() {
        var harness = new Harness(adminAccess());
        var student = student();
        when(harness.students.findById(1L)).thenReturn(Optional.of(student));
        when(harness.submissions.countActiveByStudentId(1L)).thenReturn(2L);

        var changedNumber = assertThrows(BizException.class, () -> harness.service.update(1L,
                new StudentManualService.ManualInput("2026999999", "测试学生", "男", "数字技术应用产业学院",
                        "计算机科学与技术", "计科2026级1班", 2026, null, null)));
        assertTrue(changedNumber.getMessage().contains("学号不可修改"), changedNumber.getMessage());

        var classChange = assertThrows(BizException.class, () -> harness.service.update(1L, input("计科2026级2班")));
        assertEquals(409, classChange.getCode());
        assertTrue(classChange.getMessage().contains("不能更换班级"), classChange.getMessage());
        verify(harness.students, never()).save(any());

        // 不改班级时可以更新联系方式等字段，并写审计日志。
        var updated = harness.service.update(1L, input("计科2026级1班"));
        assertEquals("13800002222", updated.phone());
        var audit = harness.capturedAudit();
        assertEquals(AuditOperation.UPDATE_STUDENT, audit.getOperation());
        assertTrue(audit.getChanges().contains("phone"), audit.getChanges());
    }

    @Test void frozenStudentCannotBeEdited() {
        var harness = new Harness(adminAccess());
        var student = student();
        student.setGraduatedFrozen(true);
        when(harness.students.findById(1L)).thenReturn(Optional.of(student));

        var error = assertThrows(BizException.class, () -> harness.service.update(1L, input("计科2026级1班")));
        assertEquals(409, error.getCode());
        assertTrue(error.getMessage().contains("冻结"), error.getMessage());
    }

    @Test void nonAdminCannotAddOrEdit() {
        var harness = new Harness(studentAccess());
        var createError = assertThrows(BizException.class, () -> harness.service.create(input()));
        assertEquals(403, createError.getCode());
        var updateError = assertThrows(BizException.class, () -> harness.service.update(1L, input("计科2026级1班")));
        assertEquals(403, updateError.getCode());
        verify(harness.users, never()).save(any());
        verify(harness.students, never()).save(any());
    }

    /* ---------------- harness ---------------- */

    private static final class Harness {
        final EvaluationStudentRepository students = mock(EvaluationStudentRepository.class);
        final EvaluationSubmissionRepository submissions = mock(EvaluationSubmissionRepository.class);
        final UserRepository users = mock(UserRepository.class);
        final StudentOrgUnitRepository orgUnits = mock(StudentOrgUnitRepository.class);
        final StudentRoleService roleService = mock(StudentRoleService.class);
        final EvaluationAuditService auditLog = mock(EvaluationAuditService.class);
        final PasswordEncoder encoder = mock(PasswordEncoder.class);
        final StudentManualService service;

        Harness(EvaluationAccess access) {
            service = new StudentManualService(students, submissions, users, orgUnits, roleService, access,
                    auditLog, encoder);
            when(orgUnits.findByEnabledTrueOrderByCollegeAscMajorAscClassNameAsc()).thenReturn(List.of(
                    unit("计算机科学与技术", "计科2026级1班"),
                    unit("计算机科学与技术", "计科2026级2班"),
                    unit("软件工程", "软工2026级1班")));
            when(encoder.encode(anyString())).thenReturn("bcrypt-hash");
            when(users.save(any(User.class))).thenAnswer(invocation -> {
                User saved = invocation.getArgument(0);
                if (saved.getId() == null) ReflectionTestUtils.setField(saved, "id", 200L);
                return saved;
            });
            when(students.save(any(EvaluationStudent.class))).thenAnswer(invocation -> {
                EvaluationStudent saved = invocation.getArgument(0);
                if (saved.getId() == null) ReflectionTestUtils.setField(saved, "id", 300L);
                return saved;
            });
            when(roleService.defaultAuthorities()).thenReturn("ROLE_STUDENT");
            when(roleService.ensureDefault(any())).thenReturn(new StudentRole());
            when(users.findById(any())).thenAnswer(invocation -> {
                User user = new User();
                user.setUsername("2026990001");
                user.setDisplayName("测试学生");
                return Optional.of(user);
            });
        }

        AuditEntry capturedAudit() {
            var captor = ArgumentCaptor.forClass(AuditEntry.class);
            verify(auditLog, atLeastOnce()).record(captor.capture());
            return captor.getValue();
        }
    }

    private static StudentManualService.ManualInput input() {
        return new StudentManualService.ManualInput("2026990001", "测试学生", "男", "数字技术应用产业学院",
                "计算机科学与技术", "计科2026级1班", 2026, "13800001111", "网页端补录");
    }

    private static StudentManualService.ManualInput input(String className) {
        return new StudentManualService.ManualInput("2026990001", "测试学生", "男", "数字技术应用产业学院",
                "计算机科学与技术", className, 2026, "13800002222", "调整联系方式");
    }

    private static EvaluationStudent student() {
        var student = new EvaluationStudent();
        student.setId(1L);
        student.setUserId(7L);
        student.setStudentNumber("2026990001");
        student.setClassName("计科2026级1班");
        student.setCollege("数字技术应用产业学院");
        student.setMajor("计算机科学与技术");
        student.setGender("男");
        student.setEnrollmentYear(2026);
        student.setPhone("13800001111");
        student.setRosterActive(true);
        return student;
    }

    private static StudentOrgUnit unit(String major, String className) {
        var unit = new StudentOrgUnit();
        unit.setCollege("数字技术应用产业学院");
        unit.setMajor(major);
        unit.setClassName(className);
        unit.setEnabled(true);
        return unit;
    }

    private static EvaluationAccess adminAccess() {
        return new EvaluationAccess(() -> new CurrentUser(9L, "admin", "张老师", Set.of("ROLE_ADMIN")));
    }

    private static EvaluationAccess studentAccess() {
        return new EvaluationAccess(() -> new CurrentUser(7L, "2026990001", "测试学生", Set.of("ROLE_STUDENT")));
    }
}
