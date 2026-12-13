package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.AuditEntry;
import com.example.one_stop_network.evaluation.audit.AuditOperation;
import com.example.one_stop_network.evaluation.audit.EvaluationAuditService;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 角色权限等级调整：名单导入即创建角色，后续只有辅导员（管理员）与超管能改；
 * 学生本人、普通老师都不能提升自己的等级，且每次调整都写审计日志。
 */
class StudentRoleServiceTest {

    @Test void studentCannotRaiseOwnRoleLevel() {
        var harness = new Harness(studentAccess(7L));
        when(harness.students.findById(1L)).thenReturn(Optional.of(student()));

        var error = assertThrows(BizException.class,
                () -> harness.service.update(1L, "SCHOOL_UNION", "自己升职"));
        assertEquals(403, error.getCode());
        verify(harness.roles, never()).save(any());
    }

    @Test void teacherWithoutAdminRoleCannotChangeRoleLevel() {
        var harness = new Harness(new EvaluationAccess(
                () -> new CurrentUser(5L, "teacher", "王老师", Set.of("ROLE_TEACHER"))));
        when(harness.students.findById(1L)).thenReturn(Optional.of(student()));

        var error = assertThrows(BizException.class,
                () -> harness.service.update(1L, "SCHOOL_UNION", null));
        assertEquals(403, error.getCode());
        verify(harness.roles, never()).save(any());
    }

    @Test void adminUpgradesLevelSynchronizesAuthoritiesAndWritesAudit() {
        var harness = new Harness(adminAccess());
        when(harness.students.findById(1L)).thenReturn(Optional.of(student()));
        var existingRole = new StudentRole();
        existingRole.setStudentId(1L);
        existingRole.setStudentNumber("2026000001");
        existingRole.setRoleCode("STUDENT");
        existingRole.setRoleLevel(1);
        existingRole.setAuthorities("ROLE_STUDENT");
        when(harness.roles.findByStudentId(1L)).thenReturn(Optional.of(existingRole));
        var user = new User();
        user.setUsername("2026000001");
        user.setAuthorities("ROLE_STUDENT");
        when(harness.users.findById(7L)).thenReturn(Optional.of(user));

        var view = harness.service.update(1L, "SCHOOL_UNION", "当选校学生会干事");

        assertEquals("SCHOOL_UNION", view.roleCode());
        assertEquals(4, view.level());
        assertEquals(4, existingRole.getRoleLevel());
        assertTrue(existingRole.getAuthorities().contains("ROLE_SCHOOL_UNION"));
        assertEquals("ROLE_SCHOOL_UNION,ROLE_STUDENT,ROLE_STUDENT_UNION", user.getAuthorities());
        verify(harness.users).save(user);

        var captor = ArgumentCaptor.forClass(AuditEntry.class);
        verify(harness.auditLog).record(captor.capture());
        var entry = captor.getValue();
        assertEquals(AuditOperation.UPDATE_ROLE, entry.getOperation());
        assertEquals(1L, entry.getStudentId());
        assertTrue(entry.getReason().contains("校学生会"), entry.getReason());
        assertTrue(entry.getChanges().contains("roleLevel"), entry.getChanges());
    }

    @Test void downgradeRemovesStaleUnionAuthorities() {
        var harness = new Harness(adminAccess());
        when(harness.students.findById(1L)).thenReturn(Optional.of(student()));
        var role = new StudentRole();
        role.setStudentId(1L);
        role.setStudentNumber("2026000001");
        role.setRoleCode("SCHOOL_UNION");
        role.setRoleLevel(4);
        role.setAuthorities("ROLE_STUDENT,ROLE_STUDENT_UNION,ROLE_SCHOOL_UNION");
        when(harness.roles.findByStudentId(1L)).thenReturn(Optional.of(role));
        var user = new User();
        user.setUsername("2026000001");
        user.setAuthorities("ROLE_STUDENT,ROLE_STUDENT_UNION,ROLE_SCHOOL_UNION");
        when(harness.users.findById(7L)).thenReturn(Optional.of(user));

        harness.service.update(1L, "STUDENT", "退出学生会");

        assertEquals(1, role.getRoleLevel());
        assertEquals("ROLE_STUDENT", user.getAuthorities());
    }

    @Test void ownerCanViewOwnRoleButCannotEdit() {
        var harness = new Harness(studentAccess(7L));
        when(harness.students.findById(1L)).thenReturn(Optional.of(student()));

        var view = harness.service.view(1L);

        assertEquals("STUDENT", view.roleCode());
        assertEquals(1, view.level());
        assertFalse(view.canEdit());
        assertEquals(4, view.options().size());
    }

    @Test void counselorCanAdjustStudentRoleButTeacherCannot() {
        var harness = new Harness(counselorAccess());
        when(harness.students.findById(1L)).thenReturn(Optional.of(student()));
        var role = new StudentRole();
        role.setStudentId(1L);
        role.setStudentNumber("2026000001");
        role.setRoleCode("STUDENT");
        role.setRoleLevel(1);
        role.setAuthorities("ROLE_STUDENT");
        when(harness.roles.findByStudentId(1L)).thenReturn(Optional.of(role));
        var user = new User();
        user.setUsername("2026000001");
        user.setAuthorities("ROLE_STUDENT");
        when(harness.users.findById(7L)).thenReturn(Optional.of(user));

        var view = harness.service.update(1L, "CLASS_COMMITTEE", "当选班委");

        assertEquals("CLASS_COMMITTEE", view.roleCode());
        assertTrue(view.canEdit());
        assertEquals("ROLE_CLASS_COMMITTEE,ROLE_STUDENT", user.getAuthorities());
    }

    @Test void counselorScopeIsLimitedToStudentRoleAndEvaluationDuties() {
        var access = counselorAccess();
        // 辅导员可做：学生角色调整、申报周期管理、申报审核、本班清单导出。
        assertTrue(access.studentRoleAdmin());
        assertTrue(access.periodAdmin());
        assertTrue(access.reviewer());
        assertTrue(access.submissionListExportAllowed());
        // 辅导员不可做：名单导入/审计等管理员专属动作、跨班导出。
        assertFalse(access.admin());
        assertFalse(access.exportWholeYearAllowed());
        assertThrows(BizException.class, access::requireAdmin);
    }

    /* ---------------- harness ---------------- */

    @Test void initializeDefaultPermissionsCreatesRoleAndBackfillsAuthorities() {
        var harness = new Harness(adminAccess());
        var student = student();
        when(harness.roles.findByStudentId(1L)).thenReturn(Optional.empty());
        var user = new User();
        user.setUsername("2026000001");
        user.setAuthorities(null);
        when(harness.users.findById(7L)).thenReturn(Optional.of(user));

        harness.service.initializeDefaultPermissions(student);

        assertEquals("ROLE_STUDENT", harness.service.defaultAuthorities());
        // 新建的普通学生角色 + 账号权限都初始化成“普通学生”的全部默认权限。
        verify(harness.roles).save(any(StudentRole.class));
        assertEquals("ROLE_STUDENT", user.getAuthorities());
        verify(harness.users).save(user);
    }

    @Test void initializeDefaultPermissionsKeepsUpgradedLevelAndOnlyFillsMissingAuthorities() {
        var harness = new Harness(adminAccess());
        var student = student();
        var role = new StudentRole();
        role.setStudentId(1L);
        role.setStudentNumber("2026000001");
        role.setRoleCode("COLLEGE_UNION");
        role.setRoleLevel(3);
        role.setAuthorities("ROLE_STUDENT,ROLE_STUDENT_UNION");
        when(harness.roles.findByStudentId(1L)).thenReturn(Optional.of(role));
        var user = new User();
        user.setUsername("2026000001");
        user.setAuthorities("ROLE_STUDENT");
        when(harness.users.findById(7L)).thenReturn(Optional.of(user));

        harness.service.initializeDefaultPermissions(student);

        // 不降级：保留院学生会，并把缺失的默认权限补齐。
        assertEquals(3, role.getRoleLevel());
        assertEquals("ROLE_STUDENT,ROLE_STUDENT_UNION", user.getAuthorities());
        verify(harness.users).save(user);
    }

    private static final class Harness {
        final StudentRoleRepository roles = mock(StudentRoleRepository.class);
        final EvaluationStudentRepository students = mock(EvaluationStudentRepository.class);
        final UserRepository users = mock(UserRepository.class);
        final EvaluationAuditService auditLog = mock(EvaluationAuditService.class);
        final StudentRoleService service;

        Harness(EvaluationAccess access) {
            service = new StudentRoleService(roles, students, users, access, auditLog);
            when(roles.save(any(StudentRole.class))).thenAnswer(invocation -> invocation.getArgument(0));
        }
    }

    private static EvaluationStudent student() {
        var student = new EvaluationStudent();
        student.setId(1L);
        student.setUserId(7L);
        student.setStudentNumber("2026000001");
        student.setClassName("计科2026级1班");
        return student;
    }

    private static EvaluationAccess adminAccess() {
        return new EvaluationAccess(() -> new CurrentUser(9L, "admin", "张老师", Set.of("ROLE_ADMIN")));
    }

    private static EvaluationAccess counselorAccess() {
        return new EvaluationAccess(() -> new CurrentUser(8L, "T2026001", "王老师",
                Set.of("ROLE_TEACHER", "ROLE_COUNSELOR")));
    }

    private static EvaluationAccess studentAccess(Long userId) {
        return new EvaluationAccess(() -> new CurrentUser(userId, "2026000001", "林小满", Set.of("ROLE_STUDENT")));
    }
}
