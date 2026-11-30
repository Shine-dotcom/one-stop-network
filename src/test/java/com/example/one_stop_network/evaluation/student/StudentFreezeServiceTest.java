package com.example.one_stop_network.evaluation.student;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.AuditEntry;
import com.example.one_stop_network.evaluation.audit.AuditOperation;
import com.example.one_stop_network.evaluation.audit.EvaluationAuditService;
import com.example.one_stop_network.evaluation.domain.EvaluationPeriod;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.domain.EvaluationSubmission;
import com.example.one_stop_network.evaluation.domain.PeriodStatus;
import com.example.one_stop_network.evaluation.domain.ReviewStatus;
import com.example.one_stop_network.evaluation.repository.EvaluationPeriodRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationSubmissionRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.evaluation.submission.EvaluationChangedEvent;
import com.example.one_stop_network.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StudentFreezeServiceTest {

    @Test void freezeIsImmediateAndRecordsAuditWithReason() {
        var students = mock(EvaluationStudentRepository.class);
        var submissions = mock(EvaluationSubmissionRepository.class);
        var periods = mock(EvaluationPeriodRepository.class);
        var auditLog = mock(EvaluationAuditService.class);
        var events = mock(ApplicationEventPublisher.class);
        var service = service(students, submissions, periods, adminAccess(), auditLog, events);

        var student = student(false);
        var period = period();
        when(students.findById(1L)).thenReturn(Optional.of(student));
        when(periods.findAll()).thenReturn(List.of(period));
        when(submissions.findAllActive()).thenReturn(List.of(
                submission(ReviewStatus.PENDING), submission(ReviewStatus.IN_REVIEW), submission(ReviewStatus.APPROVED)));

        var frozen = service.freeze(1L, "2026 届毕业");

        assertTrue(frozen.isGraduatedFrozen());
        assertEquals("2026 届毕业", frozen.getFrozenReason());
        assertNotNull(frozen.getFrozenAt());
        verify(students).save(student);
        var entry = capturedAudit(auditLog);
        assertEquals(AuditOperation.STUDENT_FROZEN, entry.getOperation());
        assertEquals(1L, entry.getStudentId());
        assertEquals("2026 届毕业", entry.getReason());
        assertTrue(entry.getRemark().contains("在途申报 2 条"));
        // 冻结后立即通知该班未归档周期重算：冻结学生不参评。
        verify(events).publishEvent(new EvaluationChangedEvent(2L, 1L, EvaluationChangedEvent.Kind.STUDENT_CHANGED));
    }

    @Test void unfreezeRequiresReasonAndRestoresSubmissionEligibility() {
        var students = mock(EvaluationStudentRepository.class);
        var submissions = mock(EvaluationSubmissionRepository.class);
        var periods = mock(EvaluationPeriodRepository.class);
        var auditLog = mock(EvaluationAuditService.class);
        var events = mock(ApplicationEventPublisher.class);
        var service = service(students, submissions, periods, adminAccess(), auditLog, events);

        var student = student(true);
        when(students.findById(1L)).thenReturn(Optional.of(student));
        when(periods.findAll()).thenReturn(List.of(period()));

        assertThrows(BizException.class, () -> service.unfreeze(1L, "   "));
        verify(students, never()).save(any());

        var unfrozen = service.unfreeze(1L, "延期毕业，经学院批准复学");
        assertFalse(unfrozen.isGraduatedFrozen());
        assertNull(unfrozen.getFrozenAt());
        assertNull(unfrozen.getFrozenReason());
        var entry = capturedAudit(auditLog);
        assertEquals(AuditOperation.STUDENT_UNFROZEN, entry.getOperation());
        assertEquals("延期毕业，经学院批准复学", entry.getReason());
        assertTrue(entry.getRemark().contains("申报资格恢复"));
        verify(events).publishEvent(any(EvaluationChangedEvent.class));
    }

    @Test void onlyAdminCanChangeFreezeState() {
        var students = mock(EvaluationStudentRepository.class);
        var service = service(students, mock(EvaluationSubmissionRepository.class),
                mock(EvaluationPeriodRepository.class), studentAccess(),
                mock(EvaluationAuditService.class), mock(ApplicationEventPublisher.class));
        when(students.findById(1L)).thenReturn(Optional.of(student(false)));

        assertThrows(BizException.class, () -> service.freeze(1L, "毕业"));
        assertThrows(BizException.class, () -> service.unfreeze(1L, "复学"));
        verify(students, never()).save(any());
    }

    @Test void repeatedFreezeOrUnfreezeIsRejectedAsConflict() {
        var students = mock(EvaluationStudentRepository.class);
        var service = service(students, mock(EvaluationSubmissionRepository.class),
                mock(EvaluationPeriodRepository.class), adminAccess(),
                mock(EvaluationAuditService.class), mock(ApplicationEventPublisher.class));

        var frozen = student(true);
        when(students.findById(1L)).thenReturn(Optional.of(frozen));
        var freezeError = assertThrows(BizException.class, () -> service.freeze(1L, "毕业"));
        assertEquals(409, freezeError.getCode());

        var active = student(false);
        when(students.findById(2L)).thenReturn(Optional.of(active));
        var unfreezeError = assertThrows(BizException.class, () -> service.unfreeze(2L, "复学"));
        assertEquals(409, unfreezeError.getCode());
        verify(students, never()).save(any());
    }

    private static StudentFreezeService service(EvaluationStudentRepository students,
                                                EvaluationSubmissionRepository submissions,
                                                EvaluationPeriodRepository periods,
                                                EvaluationAccess access,
                                                EvaluationAuditService auditLog,
                                                ApplicationEventPublisher events) {
        return new StudentFreezeService(students, submissions, periods, access, auditLog, events);
    }

    private static AuditEntry capturedAudit(EvaluationAuditService auditLog) {
        var captor = ArgumentCaptor.forClass(AuditEntry.class);
        verify(auditLog).record(captor.capture());
        return captor.getValue();
    }

    private static EvaluationAccess adminAccess() {
        return new EvaluationAccess(() -> new CurrentUser(9L, "admin", "张老师", Set.of("ROLE_ADMIN")));
    }

    private static EvaluationAccess studentAccess() {
        return new EvaluationAccess(() -> new CurrentUser(7L, "student", "林小满", Set.of("ROLE_STUDENT")));
    }

    private static EvaluationStudent student(boolean frozen) {
        var student = new EvaluationStudent();
        student.setId(1L);
        student.setUserId(7L);
        student.setStudentNumber("2023010101");
        student.setClassName("计算机2301");
        student.setGraduatedFrozen(frozen);
        if (frozen) {
            student.setFrozenAt(Instant.now().minusSeconds(3600));
            student.setFrozenReason("毕业冻结");
        }
        return student;
    }

    private static EvaluationPeriod period() {
        var period = new EvaluationPeriod();
        period.setId(2L);
        period.setClassName("计算机2301");
        period.setStatus(PeriodStatus.OPEN);
        period.setArchived(false);
        return period;
    }

    private static EvaluationSubmission submission(ReviewStatus status) {
        var row = new EvaluationSubmission();
        row.setStudentId(1L);
        row.setPeriodId(2L);
        row.setStatus(status);
        return row;
    }
}
