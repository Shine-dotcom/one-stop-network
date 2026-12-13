package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.AuditEntry;
import com.example.one_stop_network.evaluation.audit.AuditOperation;
import com.example.one_stop_network.evaluation.audit.EvaluationAuditService;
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

/** 师生档案的教师部分：手动新增/编辑/停用与权限。 */
class TeacherProfileServiceTest {

    @Test void createMakesTeacherAccountAndProfile() {
        var harness = new Harness(adminAccess());
        when(harness.teachers.existsByEmployeeNo("T2026001")).thenReturn(false);
        when(harness.users.findByUsername("T2026001")).thenReturn(Optional.empty());

        var view = harness.service.create(input());

        assertEquals("T2026001", view.employeeNo());
        assertEquals("王老师", view.name());
        assertEquals("数字技术应用产业学院", view.college());
        assertEquals("讲师", view.title());
        assertEquals("辅导员", view.position());
        assertTrue(view.rosterActive());

        var userCaptor = ArgumentCaptor.forClass(User.class);
        verify(harness.users).save(userCaptor.capture());
        assertEquals("ROLE_TEACHER", userCaptor.getValue().getAuthorities());
        assertEquals("王老师", userCaptor.getValue().getDisplayName());
        verify(harness.teachers).save(any(TeacherProfile.class));

        var audit = harness.capturedAudit();
        assertEquals(AuditOperation.CREATE_TEACHER, audit.getOperation());
        assertTrue(audit.getAfterSnapshot().contains("T2026001"), audit.getAfterSnapshot());
    }

    @Test void rejectsDuplicateEmployeeNoAndInvalidFields() {
        var harness = new Harness(adminAccess());
        when(harness.teachers.existsByEmployeeNo(anyString())).thenReturn(true);
        var duplicate = assertThrows(BizException.class, () -> harness.service.create(input()));
        assertEquals(409, duplicate.getCode());
        assertTrue(duplicate.getMessage().contains("工号已存在"), duplicate.getMessage());
        verify(harness.users, never()).save(any());

        var invalid = assertThrows(BizException.class, () -> harness.service.create(
                new TeacherProfileService.TeacherInput("", "", "未知", "", null, null, "123", "bad-email", null)));
        assertTrue(invalid.getMessage().contains("工号不能为空"), invalid.getMessage());
        assertTrue(invalid.getMessage().contains("姓名不能为空"), invalid.getMessage());
        assertTrue(invalid.getMessage().contains("性别只能填写"), invalid.getMessage());
        assertTrue(invalid.getMessage().contains("学院不能为空"), invalid.getMessage());
        assertTrue(invalid.getMessage().contains("联系电话格式不正确"), invalid.getMessage());
        assertTrue(invalid.getMessage().contains("邮箱格式不正确"), invalid.getMessage());
    }

    @Test void editKeepsEmployeeNoAndDisableTogglesAccount() {
        var harness = new Harness(adminAccess());
        var teacher = teacher();
        when(harness.teachers.findById(1L)).thenReturn(Optional.of(teacher));
        var user = new User();
        user.setUsername("T2026001");
        user.setDisplayName("王老师");
        user.setEnabled(true);
        when(harness.users.findById(9L)).thenReturn(Optional.of(user));

        var changedNo = assertThrows(BizException.class, () -> harness.service.update(1L,
                new TeacherProfileService.TeacherInput("T9999", "王老师", "男", "数字技术应用产业学院",
                        null, null, null, null, null)));
        assertTrue(changedNo.getMessage().contains("工号不可修改"), changedNo.getMessage());

        var updated = harness.service.update(1L, new TeacherProfileService.TeacherInput("T2026001", "王老师",
                "男", "数字技术应用产业学院", "副教授", "班主任", "13800001111", "wang@example.edu.cn", "晋升"));
        assertEquals("副教授", updated.title());
        assertEquals("wang@example.edu.cn", updated.email());

        var disabled = harness.service.toggleActive(1L, false, "调离学校");
        assertFalse(disabled.rosterActive());
        assertFalse(user.getEnabled());
        var audit = harness.capturedAudit();
        assertEquals(AuditOperation.TEACHER_DISABLED, audit.getOperation());
        assertEquals("调离学校", audit.getRemark());
    }

    @Test void nonAdminCannotManageTeachers() {
        var harness = new Harness(studentAccess());
        var createError = assertThrows(BizException.class, () -> harness.service.create(input()));
        assertEquals(403, createError.getCode());
        var toggleError = assertThrows(BizException.class, () -> harness.service.toggleActive(1L, false, "x"));
        assertEquals(403, toggleError.getCode());
    }

    @Test void changeRoleGrantsAndRevokesCounselorAuthorityAndWritesAudit() {
        var harness = new Harness(adminAccess());
        var teacher = teacher();
        when(harness.teachers.findById(1L)).thenReturn(Optional.of(teacher));
        var user = new User();
        user.setUsername("T2026001");
        user.setAuthorities("ROLE_TEACHER");
        user.setEnabled(true);
        when(harness.users.findById(9L)).thenReturn(Optional.of(user));

        var promoted = harness.service.changeRoles(1L, List.of("COUNSELOR"), null, "转任辅导员");

        assertEquals(List.of("TEACHER","COUNSELOR"), promoted.roles());
        assertTrue(promoted.roleLabels().contains("辅导员"));
        assertTrue(user.getAuthorities().contains("ROLE_COUNSELOR"));
        var audit = harness.capturedAudit();
        assertEquals(AuditOperation.TEACHER_ROLE_CHANGED, audit.getOperation());
        assertTrue(audit.getAfterSnapshot().contains("ROLE_COUNSELOR"), audit.getAfterSnapshot());

        var revoked = harness.service.changeRoles(1L, List.of("TEACHER"), null, "不再担任辅导员");

        assertEquals(List.of("TEACHER"), revoked.roles());
        assertEquals("ROLE_TEACHER", user.getAuthorities());
    }

    @Test void headTeacherRoleRequiresAndStoresClassBindings() {
        var harness = new Harness(adminAccess());
        var teacher = teacher();
        when(harness.teachers.findById(1L)).thenReturn(Optional.of(teacher));
        var user = new User();
        user.setUsername("T2026001");
        user.setAuthorities("ROLE_TEACHER");
        user.setEnabled(true);
        when(harness.users.findById(9L)).thenReturn(Optional.of(user));
        var unit = new StudentOrgUnit();
        unit.setClassName("计科2026级1班");
        when(harness.orgUnits.findAll()).thenReturn(List.of(unit));
        // 用一个内存列表模拟绑定表：delete 清空、save 追加，view() 再按 userId 读回。
        var stored = new java.util.ArrayList<TeacherClassBinding>();
        when(harness.bindings.findByUserIdOrderByClassNameAsc(9L))
                .thenAnswer(invocation -> List.copyOf(stored));
        when(harness.bindings.save(any(TeacherClassBinding.class))).thenAnswer(invocation -> {
            TeacherClassBinding item = invocation.getArgument(0);
            stored.add(item);
            return item;
        });
        org.mockito.Mockito.doAnswer(invocation -> {
            stored.clear();
            return null;
        }).when(harness.bindings).deleteByUserId(9L);

        var view = harness.service.changeRoles(1L, List.of("HEAD_TEACHER"), List.of("计科2026级1班"), "任命班主任");

        assertTrue(view.roles().contains("HEAD_TEACHER"), view.roles().toString());
        assertEquals(List.of("计科2026级1班"), view.classNames());
        assertTrue(user.getAuthorities().contains("ROLE_HEAD_TEACHER"));
        verify(harness.bindings).save(any(TeacherClassBinding.class));

        var missing = assertThrows(BizException.class,
                () -> harness.service.changeRoles(1L, List.of("HEAD_TEACHER"), List.of(), "未选班级"));
        assertTrue(missing.getMessage().contains("至少绑定一个班级"), missing.getMessage());
    }

    @Test void changeRolePreservesNonTeacherAuthorities() {
        var harness = new Harness(adminAccess());
        var teacher = teacher();
        when(harness.teachers.findById(1L)).thenReturn(Optional.of(teacher));
        var user = new User();
        user.setUsername("T2026001");
        user.setAuthorities("ROLE_ADMIN,ROLE_TEACHER");
        user.setEnabled(true);
        when(harness.users.findById(9L)).thenReturn(Optional.of(user));

        harness.service.changeRoles(1L, List.of("COUNSELOR"), null, null);

        assertTrue(user.getAuthorities().contains("ROLE_ADMIN"), user.getAuthorities());
        assertTrue(user.getAuthorities().contains("ROLE_COUNSELOR"), user.getAuthorities());
        assertTrue(user.getAuthorities().contains("ROLE_TEACHER"), user.getAuthorities());
    }

    @Test void counselorCannotChangeTeacherRole() {
        var harness = new Harness(counselorAccess());
        var error = assertThrows(BizException.class, () -> harness.service.changeRoles(1L, List.of("COUNSELOR"), null, null));
        assertEquals(403, error.getCode());
    }

    /* ---------------- harness ---------------- */

    private static final class Harness {
        final TeacherProfileRepository teachers = mock(TeacherProfileRepository.class);
        final UserRepository users = mock(UserRepository.class);
        final EvaluationAuditService auditLog = mock(EvaluationAuditService.class);
        final TeacherClassBindingRepository bindings = mock(TeacherClassBindingRepository.class);
        final StudentOrgUnitRepository orgUnits = mock(StudentOrgUnitRepository.class);
        final PasswordEncoder encoder = mock(PasswordEncoder.class);
        final TeacherProfileService service;

        Harness(EvaluationAccess access) {
            service = new TeacherProfileService(teachers, users, bindings, orgUnits, access, auditLog, encoder);
            when(encoder.encode(anyString())).thenReturn("bcrypt-hash");
            when(users.save(any(User.class))).thenAnswer(invocation -> {
                User saved = invocation.getArgument(0);
                if (saved.getId() == null) ReflectionTestUtils.setField(saved, "id", 9L);
                return saved;
            });
            when(teachers.save(any(TeacherProfile.class))).thenAnswer(invocation -> {
                TeacherProfile saved = invocation.getArgument(0);
                if (saved.getId() == null) ReflectionTestUtils.setField(saved, "id", 1L);
                return saved;
            });
            when(users.findById(9L)).thenAnswer(invocation -> {
                User user = new User();
                user.setUsername("T2026001");
                user.setDisplayName("王老师");
                user.setAuthorities("ROLE_TEACHER");
                user.setEnabled(true);
                return Optional.of(user);
            });
        }

        AuditEntry capturedAudit() {
            var captor = ArgumentCaptor.forClass(AuditEntry.class);
            verify(auditLog, atLeastOnce()).record(captor.capture());
            return captor.getValue();
        }
    }

    private static TeacherProfileService.TeacherInput input() {
        return new TeacherProfileService.TeacherInput("T2026001", "王老师", "男", "数字技术应用产业学院",
                "讲师", "辅导员", "13800001111", "wang@example.edu.cn", "新入职");
    }

    private static TeacherProfile teacher() {
        var teacher = new TeacherProfile();
        ReflectionTestUtils.setField(teacher, "id", 1L);
        teacher.setUserId(9L);
        teacher.setEmployeeNo("T2026001");
        teacher.setName("王老师");
        teacher.setGender("男");
        teacher.setCollege("数字技术应用产业学院");
        teacher.setTitle("讲师");
        teacher.setRosterActive(true);
        return teacher;
    }

    private static EvaluationAccess adminAccess() {
        return new EvaluationAccess(() -> new CurrentUser(1L, "admin", "张老师", Set.of("ROLE_ADMIN")));
    }

    private static EvaluationAccess studentAccess() {
        return new EvaluationAccess(() -> new CurrentUser(7L, "2026990001", "学生", Set.of("ROLE_STUDENT")));
    }

    private static EvaluationAccess counselorAccess() {
        return new EvaluationAccess(() -> new CurrentUser(8L, "T2026001", "王老师",
                Set.of("ROLE_TEACHER", "ROLE_COUNSELOR")));
    }
}
