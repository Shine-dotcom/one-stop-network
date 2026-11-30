package com.example.one_stop_network.evaluation.export;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.domain.*;
import com.example.one_stop_network.evaluation.material.EvaluationMaterialRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationPeriodRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationSubmissionRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EvaluationSubmissionExportServiceTest {

    @Test
    void superAdminExportBuildsWorkbookAndWritesAuditLog() throws Exception {
        var periods = mock(EvaluationPeriodRepository.class);
        var submissions = mock(EvaluationSubmissionRepository.class);
        var students = mock(EvaluationStudentRepository.class);
        var materials = mock(EvaluationMaterialRepository.class);
        var users = mock(UserRepository.class);
        var logs = mock(EvaluationExportLogRepository.class);
        var files = mock(EvaluationExportFileRepository.class);
        var access = mock(EvaluationAccess.class);
        var user = new CurrentUser(1L, "superadmin", "超级管理员",
                Set.of("ROLE_SUPER_ADMIN"));
        when(access.current()).thenReturn(user);
        when(access.exportWholeYearAllowed()).thenReturn(true);
        doNothing().when(access).requireSubmissionListExport();

        var service = new EvaluationSubmissionExportService(periods, submissions, students, materials, users,
                logs, files, access);

        var period = new EvaluationPeriod();
        period.setId(2L);
        period.setAcademicYear("2026-2027");
        period.setClassName("软件工程2026级1班");
        when(periods.findByAcademicYearAndClassNameOrderByIdAsc("2026-2027", "软件工程2026级1班"))
                .thenReturn(List.of(period));

        var submission = new EvaluationSubmission();
        submission.setId(9L);
        submission.setStudentId(3L);
        submission.setPeriodId(2L);
        submission.setCategory(EvaluationCategory.MORAL);
        submission.setTitle("志愿服务");
        submission.setDescription("社区服务 20 小时");
        submission.setStatus(ReviewStatus.APPROVED);
        submission.setApprovedScore(new BigDecimal("2.5000"));
        submission.setReviewerId(4L);
        submission.setCreatedAt(Instant.parse("2026-11-01T02:00:00Z"));
        when(submissions.findActiveByPeriodId(2L)).thenReturn(List.of(submission));

        var student = new EvaluationStudent();
        student.setId(3L);
        student.setUserId(30L);
        student.setStudentNumber("20260001");
        student.setClassName("软件工程2026级1班");
        when(students.findAllById(anyIterable())).thenReturn(List.of(student));

        var studentUser = mock(User.class);
        when(studentUser.getId()).thenReturn(30L);
        when(studentUser.getDisplayName()).thenReturn("张三");
        var reviewer = mock(User.class);
        when(reviewer.getId()).thenReturn(4L);
        when(reviewer.getDisplayName()).thenReturn("审核老师");
        when(reviewer.getUsername()).thenReturn("teacher");
        when(users.findAllById(anyIterable())).thenReturn(List.of(studentUser, reviewer));
        when(materials.findActiveBySubmissionId(9L)).thenReturn(List.of());

        var result = service.createSubmissionList(new EvaluationSubmissionExportService.ExportRequest(
                "2026-2027", "软件工程2026级1班", null, null, null));

        assertEquals(1, result.rowCount());
        assertEquals(14, result.fields().size());
        assertTrue(result.filename().endsWith(".xlsx"));
        assertTrue(result.filters().contains("学年=2026-2027"));
        assertTrue(result.downloadUrl().contains(result.fileId()));

        var fileCaptor = ArgumentCaptor.forClass(EvaluationExportFile.class);
        verify(files).save(fileCaptor.capture());
        Map<String, String> entries = unzip(fileCaptor.getValue().getContent());
        String sheet = entries.get("xl/worksheets/sheet1.xml");
        assertTrue(sheet.contains("张三"));
        assertTrue(sheet.contains("20260001"));
        assertTrue(sheet.contains("志愿服务"));
        assertTrue(sheet.contains("已通过（计分 2.5）"));
        assertTrue(entries.get("docProps/core.xml").contains("超级管理员"));

        var logCaptor = ArgumentCaptor.forClass(EvaluationExportLog.class);
        verify(logs).save(logCaptor.capture());
        var log = logCaptor.getValue();
        assertEquals("SUBMISSION_LIST", log.getExportType());
        assertEquals("superadmin", log.getExporterAccount());
        assertEquals(1, log.getRowCount());
        assertTrue(log.getFilters().contains("软件工程2026级1班"));
        assertTrue(log.getFieldScope().contains("审核结论与理由"));

        when(files.findByFileId(result.fileId())).thenReturn(Optional.of(fileCaptor.getValue()));
        var payload = service.download(result.fileId());
        assertArrayEquals(fileCaptor.getValue().getContent(), payload.content());
    }

    @Test
    void counselorMustChooseSingleClass() {
        var access = mock(EvaluationAccess.class);
        when(access.current()).thenReturn(new CurrentUser(2L, "admin", "辅导员", Set.of("ROLE_ADMIN")));
        when(access.exportWholeYearAllowed()).thenReturn(false);
        doNothing().when(access).requireSubmissionListExport();
        var service = new EvaluationSubmissionExportService(mock(EvaluationPeriodRepository.class),
                mock(EvaluationSubmissionRepository.class), mock(EvaluationStudentRepository.class),
                mock(EvaluationMaterialRepository.class), mock(UserRepository.class),
                mock(EvaluationExportLogRepository.class), mock(EvaluationExportFileRepository.class), access);

        assertThrows(BizException.class, () -> service.createSubmissionList(
                new EvaluationSubmissionExportService.ExportRequest("2026-2027", null, null, null, null)));
    }

    private static Map<String, String> unzip(byte[] bytes) throws Exception {
        Map<String, String> entries = new java.util.LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return entries;
    }
}
