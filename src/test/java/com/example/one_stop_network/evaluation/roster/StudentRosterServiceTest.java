package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.AuditEntry;
import com.example.one_stop_network.evaluation.audit.AuditOperation;
import com.example.one_stop_network.evaluation.audit.EvaluationAuditService;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.grade.service.GradeTemplateWriter;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationSubmissionRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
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
 * 学生名单导入的核心约束：
 * - 校验与入库分离：预览不写任何学生/用户；
 * - 全部通过才提交：有失败行时确认被拒绝；
 * - 全量覆盖必须二次确认；
 * - 重复确认幂等，不重复写入；
 * - 导入即创建账号与默认角色；
 * - 全量覆盖只把名单外学生移出在册，不删除历史数据。
 */
class StudentRosterServiceTest {

    private static final List<String> HEADERS = StudentRosterParser.HEADERS;

    @Test void previewOnlyValidatesAndKeepsBatchPendingWithoutWritingStudents() {
        var harness = new Harness();
        var file = file(List.of(
                HEADERS,
                List.of("2026000001", "张三", "男", "数字技术应用产业学院", "计算机科学与技术", "计科2026级1班", "2026", "13800001111"),
                List.of("2026000002", "李四", "女", "数字技术应用产业学院", "计算机科学与技术", "计科2026级1班", "2026", ""),
                List.of("2026000003", "王五", "男", "数字技术应用产业学院", "计算机科学与技术", "不存在班", "2026", "")));

        var preview = harness.service.preview(file, "INCREMENTAL", "SKIP");

        assertEquals(3, preview.batch().totalRows());
        assertEquals(2, preview.batch().newRows());
        assertEquals(1, preview.batch().errorRows());
        assertEquals("PARSED", preview.batch().status());
        assertTrue(preview.batch().errorSummary().contains("班级不存在：不存在班"), preview.batch().errorSummary());
        assertTrue(preview.removals().isEmpty());
        verify(harness.students, never()).save(any());
        verify(harness.users, never()).save(any());
        verify(harness.roleService, never()).defaultAuthorities();
    }

    @Test void confirmRejectsBatchWithFailedRowsSoNothingIsWritten() {
        var harness = new Harness();
        var batch = parsedBatch(1L, ImportMode.INCREMENTAL, 0, 1);
        when(harness.batches.findById(1L)).thenReturn(Optional.of(batch));

        var error = assertThrows(BizException.class, () -> harness.service.confirm(1L, false, null));
        assertTrue(error.getMessage().contains("未通过校验"), error.getMessage());
        verify(harness.students, never()).save(any());
        verify(harness.users, never()).save(any());
    }

    @Test void fullOverwriteRequiresExplicitSecondConfirmation() {
        var harness = new Harness();
        var batch = parsedBatch(1L, ImportMode.FULL, 0, 0);
        when(harness.batches.findById(1L)).thenReturn(Optional.of(batch));
        when(harness.rows.findByBatchIdOrderByRowNumberAsc(1L)).thenReturn(List.of());

        var error = assertThrows(BizException.class, () -> harness.service.confirm(1L, false, null));
        assertTrue(error.getMessage().contains("二次确认"), error.getMessage());
        assertEquals("PARSED", batch.getStatus().name());
    }

    @Test void confirmCreatesAccountsAndDefaultRolesAndIsIdempotent() {
        var harness = new Harness();
        var batch = parsedBatch(1L, ImportMode.INCREMENTAL, 2, 0);
        batch.setTotalRows(2);
        when(harness.batches.findById(1L)).thenReturn(Optional.of(batch));
        when(harness.rows.findByBatchIdOrderByRowNumberAsc(1L)).thenReturn(List.of(
                row(2, "2026000001", "张三", RowAction.NEW),
                row(3, "2026000002", "李四", RowAction.NEW)));
        when(harness.users.findByUsername(anyString())).thenReturn(Optional.empty());

        var result = harness.service.confirm(1L, false, "首批新生");

        assertEquals("CONFIRMED", result.status());
        assertEquals(2, result.createdRows());
        assertEquals(0, result.errorRows());
        verify(harness.users, times(2)).save(any(User.class));
        verify(harness.students, times(2)).save(any(EvaluationStudent.class));
        verify(harness.roleService, times(2)).initializeDefaultPermissions(any(EvaluationStudent.class));

        var captured = ArgumentCaptor.forClass(EvaluationStudent.class);
        verify(harness.students, times(2)).save(captured.capture());
        assertEquals("计算机科学与技术", captured.getAllValues().get(0).getMajor());
        assertEquals("13800001111", captured.getAllValues().get(0).getPhone());
        assertTrue(captured.getAllValues().get(0).isRosterActive());

        var audit = harness.capturedAudit();
        assertEquals(AuditOperation.STUDENT_IMPORTED, audit.getOperation());
        assertTrue(audit.getRemark().contains("文件=students.xlsx"), audit.getRemark());
        assertTrue(audit.getRemark().contains("模式=增量导入"), audit.getRemark());
        assertTrue(audit.getRemark().contains("新增=2"), audit.getRemark());

        // 幂等：再次确认同一批次不再写入任何学生。
        harness.service.confirm(1L, false, "首批新生");
        verify(harness.users, times(2)).save(any(User.class));
        verify(harness.students, times(2)).save(any(EvaluationStudent.class));
    }

    @Test void fullOverwriteRemovesAbsentStudentsFromRosterButKeepsTheirHistory() {
        var harness = new Harness();
        var batch = parsedBatch(1L, ImportMode.FULL, 1, 0);
        batch.setTotalRows(1);
        batch.setRemoveRows(1);
        when(harness.batches.findById(1L)).thenReturn(Optional.of(batch));
        when(harness.rows.findByBatchIdOrderByRowNumberAsc(1L)).thenReturn(List.of(
                row(2, "2026000001", "张三", RowAction.NEW)));
        when(harness.users.findByUsername(anyString())).thenReturn(Optional.empty());

        var staying = student(10L, 100L, "2026000001", true);
        var leaving = student(11L, 101L, "2025000001", true);
        when(harness.students.findAll()).thenReturn(List.of(staying, leaving));
        var leavingUser = new User();
        leavingUser.setUsername("2025000001");
        leavingUser.setEnabled(true);
        when(harness.users.findById(101L)).thenReturn(Optional.of(leavingUser));

        var result = harness.service.confirm(1L, true, "全量覆盖 2026 级名单");

        assertEquals(1, result.removedRows());
        assertFalse(leaving.isRosterActive(), "名单外学生应移出在册");
        assertNotNull(leaving.getRosterRemovedAt());
        assertFalse(leavingUser.getEnabled(), "移出名单的账号应停用");
        assertTrue(staying.isRosterActive());
        // 学生档案不被删除，历史成绩与申报得以保留。
        verify(harness.students, never()).delete(any());
        verify(harness.students, never()).deleteById(any());
        var audit = harness.capturedAudit();
        assertTrue(audit.getRemark().contains("移出名单=1"), audit.getRemark());
    }

    @Test void rollbackDeletesImportedAccountsAndRevertsOverwrittenProfiles() {
        var harness = new Harness();
        var batch = parsedBatch(1L, ImportMode.INCREMENTAL, 1, 0);
        batch.setStatus(StudentImportStatus.CONFIRMED);
        batch.setTotalRows(2);
        batch.setCreatedRows(1);
        batch.setUpdatedRows(1);
        when(harness.batches.findById(1L)).thenReturn(Optional.of(batch));

        var createdRow = row(2, "2026000001", "张三", RowAction.NEW);
        createdRow.setMatchedStudentId(10L);
        var updatedRow = row(3, "2026000002", "李四", RowAction.UPDATE);
        updatedRow.setMatchedStudentId(11L);
        updatedRow.setOldClassName("计科2025级1班");
        updatedRow.setOldPhone("13800000001");
        when(harness.rows.findByBatchIdOrderByRowNumberAsc(1L)).thenReturn(List.of(createdRow, updatedRow));

        var created = student(10L, 100L, "2026000001", true);
        var updated = student(11L, 101L, "2026000002", true);
        updated.setClassName("计科2026级1班");
        when(harness.students.findById(10L)).thenReturn(Optional.of(created));
        when(harness.students.findById(11L)).thenReturn(Optional.of(updated));
        when(harness.students.findAll()).thenReturn(List.of(created, updated));
        var createdUser = new User();
        createdUser.setUsername("2026000001");
        when(harness.users.findById(100L)).thenReturn(Optional.of(createdUser));
        when(harness.roleService.findByStudentId(10L)).thenReturn(new StudentRole());
        when(harness.submissions.findAllActive()).thenReturn(List.of());
        var result = harness.service.rollback(1L, "名单导入有误");
        assertEquals(1, result.deletedAccounts(), "本批次新建的账号应被删除");
        assertEquals(1, result.revertedProfiles(), "被更新的档案应恢复原值");
        assertEquals("计科2025级1班", updated.getClassName());
        assertEquals("13800000001", updated.getPhone());
        verify(harness.students).delete(created);
        verify(harness.users).delete(createdUser);
        verify(harness.roleService).delete(any(StudentRole.class));
        assertEquals(StudentImportStatus.ROLLED_BACK, batch.getStatus());
        var audit = harness.capturedAudit();
        assertTrue(audit.getRemark().contains("删除导入账号=1"), audit.getRemark());
        assertTrue(audit.getRemark().contains("恢复档案=1"), audit.getRemark());
    }

    @Test void rollbackIsRejectedWhenImportedStudentAlreadyHasSubmissions() {
        var harness = new Harness();
        var batch = parsedBatch(1L, ImportMode.INCREMENTAL, 1, 0);
        batch.setStatus(StudentImportStatus.CONFIRMED);
        when(harness.batches.findById(1L)).thenReturn(Optional.of(batch));
        var createdRow = row(2, "2026000001", "张三", RowAction.NEW);
        createdRow.setMatchedStudentId(10L);
        when(harness.rows.findByBatchIdOrderByRowNumberAsc(1L)).thenReturn(List.of(createdRow));

        var submission = new com.example.one_stop_network.evaluation.domain.EvaluationSubmission();
        submission.setStudentId(10L);
        submission.setStatus(com.example.one_stop_network.evaluation.domain.ReviewStatus.PENDING);
        when(harness.submissions.findAllActive()).thenReturn(List.of(submission));

        var error = assertThrows(com.example.one_stop_network.common.exception.BizException.class,
                () -> harness.service.rollback(1L, "试试"));
        assertTrue(error.getMessage().contains("不能撤销"), error.getMessage());
        verify(harness.students, never()).delete(any());
        assertEquals(StudentImportStatus.CONFIRMED, batch.getStatus());
    }

    @Test void nonAdminCannotPreviewOrConfirm() {
        var harness = new Harness(new EvaluationAccess(
                () -> new CurrentUser(7L, "student", "林小满", Set.of("ROLE_STUDENT"))));
        var file = file(List.of(HEADERS,
                List.of("2026000001", "张三", "男", "数字技术应用产业学院", "计算机科学与技术", "计科2026级1班", "2026", "")));

        var previewError = assertThrows(BizException.class,
                () -> harness.service.preview(file, "INCREMENTAL", "SKIP"));
        assertEquals(403, previewError.getCode());
        var confirmError = assertThrows(BizException.class, () -> harness.service.confirm(1L, false, null));
        assertEquals(403, confirmError.getCode());
        var listError = assertThrows(BizException.class, harness.service::list);
        assertEquals(403, listError.getCode());
    }

    /* ---------------- harness ---------------- */

    private static final class Harness {
        final StudentImportBatchRepository batches = mock(StudentImportBatchRepository.class);
        final StudentImportRowRepository rows = mock(StudentImportRowRepository.class);
        final StudentOrgUnitRepository orgUnits = mock(StudentOrgUnitRepository.class);
        final EvaluationStudentRepository students = mock(EvaluationStudentRepository.class);
        final EvaluationSubmissionRepository submissions = mock(EvaluationSubmissionRepository.class);
        final UserRepository users = mock(UserRepository.class);
        final StudentRoleService roleService = mock(StudentRoleService.class);
        final StudentImportFileStore fileStore = mock(StudentImportFileStore.class);
        final EvaluationAuditService auditLog = mock(EvaluationAuditService.class);
        final PasswordEncoder encoder = mock(PasswordEncoder.class);
        final StudentRosterService service;

        Harness() {
            this(adminAccess());
        }

        Harness(EvaluationAccess access) {
            service = new StudentRosterService(batches, rows, orgUnits, students, submissions, users,
                    roleService, fileStore, access, auditLog, encoder, new ImportRollbackGuard(submissions));
            when(fileStore.sha256(any())).thenReturn("sha-256-of-file");
            when(fileStore.store(anyString(), any())).thenReturn("/data/student-imports/sha-256-of-file.xlsx");
            when(batches.save(any())).thenAnswer(invocation -> {
                StudentImportBatch saved = invocation.getArgument(0);
                if (saved.getId() == null) ReflectionTestUtils.setField(saved, "id", 1L);
                return saved;
            });
            when(rows.saveAll(any())).thenAnswer(invocation -> invocation.getArgument(0));
            when(encoder.encode(anyString())).thenReturn("bcrypt-hash");
            when(users.save(any(User.class))).thenAnswer(invocation -> {
                User saved = invocation.getArgument(0);
                if (saved.getId() == null) ReflectionTestUtils.setField(saved, "id", 200L + Math.abs(saved.getUsername().hashCode() % 50));
                return saved;
            });
            when(students.save(any(EvaluationStudent.class))).thenAnswer(invocation -> {
                EvaluationStudent saved = invocation.getArgument(0);
                if (saved.getId() == null) ReflectionTestUtils.setField(saved, "id", 300L + Math.abs(saved.getStudentNumber().hashCode() % 50));
                return saved;
            });
            when(roleService.defaultAuthorities()).thenReturn("ROLE_STUDENT");
            when(roleService.ensureDefault(any())).thenReturn(new StudentRole());
            when(orgUnits.findByEnabledTrueOrderByCollegeAscMajorAscClassNameAsc()).thenReturn(List.of(
                    unit("数字技术应用产业学院", "计算机科学与技术", "计科2026级1班"),
                    unit("数字技术应用产业学院", "软件工程", "软工2026级1班")));
            when(students.findAll()).thenReturn(List.of());
        }

        AuditEntry capturedAudit() {
            var captor = ArgumentCaptor.forClass(AuditEntry.class);
            verify(auditLog, atLeastOnce()).record(captor.capture());
            return captor.getAllValues().stream()
                    .filter(entry -> entry.getOperation() == AuditOperation.STUDENT_IMPORTED
                            || entry.getOperation() == AuditOperation.STUDENT_IMPORT_ROLLED_BACK)
                    .findFirst().orElseThrow();
        }
    }

    private static MockMultipartFile file(List<List<String>> rows) {
        return new MockMultipartFile("file", "students.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                GradeTemplateWriter.workbook(rows));
    }

    private static StudentImportBatch parsedBatch(Long id, ImportMode mode, int newRows, int errorRows) {
        var batch = new StudentImportBatch();
        ReflectionTestUtils.setField(batch, "id", id);
        batch.setOriginalFilename("students.xlsx");
        batch.setFileSha256("sha-256-of-file");
        batch.setFileSize(1024);
        batch.setMode(mode);
        batch.setDuplicatePolicy(DuplicatePolicy.SKIP);
        batch.setStatus(StudentImportStatus.PARSED);
        batch.setTotalRows(newRows + errorRows);
        batch.setNewRows(newRows);
        batch.setErrorRows(errorRows);
        batch.setCreatedAt(java.time.Instant.now());
        return batch;
    }

    private static StudentImportRow row(int rowNumber, String number, String name, RowAction action) {
        var row = new StudentImportRow();
        row.setBatchId(1L);
        row.setRowNumber(rowNumber);
        row.setStudentNumber(number);
        row.setStudentName(name);
        row.setGender("男");
        row.setCollege("数字技术应用产业学院");
        row.setMajor("计算机科学与技术");
        row.setClassName("计科2026级1班");
        row.setEnrollmentYear("2026");
        row.setPhone("13800001111");
        row.setAction(action);
        return row;
    }

    private static StudentOrgUnit unit(String college, String major, String className) {
        var unit = new StudentOrgUnit();
        unit.setCollege(college);
        unit.setMajor(major);
        unit.setClassName(className);
        unit.setEnabled(true);
        return unit;
    }

    private static EvaluationStudent student(Long id, Long userId, String number, boolean active) {
        var student = new EvaluationStudent();
        student.setId(id);
        student.setUserId(userId);
        student.setStudentNumber(number);
        student.setClassName("计科2026级1班");
        student.setRosterActive(active);
        return student;
    }

    private static EvaluationAccess adminAccess() {
        return new EvaluationAccess(() -> new CurrentUser(9L, "admin", "张老师", Set.of("ROLE_ADMIN")));
    }
}
