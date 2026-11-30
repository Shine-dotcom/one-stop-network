package com.example.one_stop_network.evaluation.submission;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.domain.*;
import com.example.one_stop_network.evaluation.repository.*;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EvaluationPeriodServiceTest {
    private final EvaluationPeriodRepository periods = mock(EvaluationPeriodRepository.class);
    private final EvaluationStudentRepository students = mock(EvaluationStudentRepository.class);
    private final EvaluationSubmissionRepository submissions = mock(EvaluationSubmissionRepository.class);
    private final EvaluationAuditRepository audits = mock(EvaluationAuditRepository.class);
    private final EvaluationNotificationRepository notifications = mock(EvaluationNotificationRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);

    private EvaluationPeriodService service(EvaluationAccess access) {
        return new EvaluationPeriodService(periods, students, submissions, audits, notifications, access,
                mock(com.example.one_stop_network.evaluation.audit.EvaluationAuditService.class), events);
    }

    private static EvaluationAccess adminAccess() {
        return new EvaluationAccess(() -> new CurrentUser(1L, "admin", "张老师", Set.of("ROLE_ADMIN")));
    }

    private static EvaluationAccess anonymousAccess() {
        return new EvaluationAccess(() -> {
            throw BizException.unauthorized("未登录");
        });
    }

    private EvaluationPeriod period(PeriodStatus status) {
        var p = new EvaluationPeriod();
        p.setId(10L);
        p.setAcademicYear("2026-2027");
        p.setClassName("软件工程一班");
        p.setStatus(status);
        p.setOpenAt(Instant.now().minusSeconds(60));
        p.setCloseAt(Instant.now().plusSeconds(3600));
        return p;
    }

    private void emptyScanRows() {
        when(periods.findByStatusAndArchivedFalseAndOpenAtLessThanEqual(eq(PeriodStatus.NOT_OPENED), any()))
                .thenReturn(List.of());
        when(periods.findByStatusAndArchivedFalseAndCloseAtLessThanEqual(eq(PeriodStatus.OPEN), any()))
                .thenReturn(List.of());
        when(periods.findByArchivedFalseAndReminderHoursIsNotNullAndReminderSentAtIsNull()).thenReturn(List.of());
    }

    @Test void scheduledOpenMovesPeriodToOpenAndWritesSystemAudit() {
        var p = period(PeriodStatus.NOT_OPENED);
        when(periods.findByStatusAndArchivedFalseAndOpenAtLessThanEqual(eq(PeriodStatus.NOT_OPENED), any()))
                .thenReturn(List.of(p));
        when(periods.lockById(10L)).thenReturn(Optional.of(p));
        when(periods.findByStatusAndArchivedFalseAndCloseAtLessThanEqual(eq(PeriodStatus.OPEN), any()))
                .thenReturn(List.of());
        when(periods.findByArchivedFalseAndReminderHoursIsNotNullAndReminderSentAtIsNull()).thenReturn(List.of());

        service(anonymousAccess()).scheduledTick();

        assertEquals(PeriodStatus.OPEN, p.getStatus());
        assertNotNull(p.getOpenedAt());
        verify(periods).save(p);
        verify(audits).save(argThat(a -> "PERIOD_AUTO_OPENED".equals(a.getAction())
                && "系统任务".equals(a.getActorName())));
    }

    @Test void scheduledCloseClosesOnceAndTriggersCalculation() {
        var p = period(PeriodStatus.OPEN);
        p.setCloseAt(Instant.now().minusSeconds(5));
        when(periods.findByStatusAndArchivedFalseAndOpenAtLessThanEqual(eq(PeriodStatus.NOT_OPENED), any()))
                .thenReturn(List.of());
        when(periods.findByStatusAndArchivedFalseAndCloseAtLessThanEqual(eq(PeriodStatus.OPEN), any()))
                .thenReturn(List.of(p));
        when(periods.lockById(10L)).thenReturn(Optional.of(p));
        when(periods.findByArchivedFalseAndReminderHoursIsNotNullAndReminderSentAtIsNull()).thenReturn(List.of());

        var service = service(anonymousAccess());
        service.scheduledTick();
        service.scheduledTick();

        assertEquals(PeriodStatus.CLOSED, p.getStatus());
        verify(events, times(1)).publishEvent(
                new EvaluationChangedEvent(10L, null, EvaluationChangedEvent.Kind.PERIOD_CLOSED));
    }

    @Test void closingReminderTargetsOnlyStudentsWithoutSubmissionsAndIsIdempotent() {
        var p = period(PeriodStatus.OPEN);
        p.setCloseAt(Instant.now().plusSeconds(3600));
        p.setReminderHours(24);
        var submitted = new EvaluationStudent();
        submitted.setId(1L); submitted.setUserId(7L); submitted.setClassName("软件工程一班");
        var missing = new EvaluationStudent();
        missing.setId(2L); missing.setUserId(8L); missing.setClassName("软件工程一班");
        when(periods.findByStatusAndArchivedFalseAndOpenAtLessThanEqual(eq(PeriodStatus.NOT_OPENED), any()))
                .thenReturn(List.of());
        when(periods.findByStatusAndArchivedFalseAndCloseAtLessThanEqual(eq(PeriodStatus.OPEN), any()))
                .thenReturn(List.of());
        when(periods.findByArchivedFalseAndReminderHoursIsNotNullAndReminderSentAtIsNull())
                .thenReturn(List.of(p)).thenReturn(List.of(p));
        when(students.findByClassName("软件工程一班")).thenReturn(List.of(submitted, missing));
        when(submissions.findByPeriodIdAndStudentId(10L, 1L)).thenReturn(List.of(new EvaluationSubmission()));
        when(submissions.findByPeriodIdAndStudentId(10L, 2L)).thenReturn(List.of());
        when(notifications.existsByPeriodIdAndUserIdAndKind(10L, 8L, "PERIOD_CLOSING")).thenReturn(false);

        var service = service(anonymousAccess());
        service.scheduledTick();
        service.scheduledTick();

        verify(notifications, times(1)).save(argThat(n -> n.getUserId().equals(8L)
                && "PERIOD_CLOSING".equals(n.getKind())));
        assertNotNull(p.getReminderSentAt());
    }

    @Test void manualOpenBeforeScheduledTimeOpensImmediatelyAndIsAuditedWithOperator() {
        var p = period(PeriodStatus.NOT_OPENED);
        p.setOpenAt(Instant.now().plusSeconds(7200));
        when(periods.lockById(10L)).thenReturn(Optional.of(p));

        var opened = service(adminAccess()).open(10L);

        assertEquals(PeriodStatus.OPEN, opened.getStatus());
        assertFalse(opened.getOpenAt().isAfter(Instant.now()));
        verify(audits).save(argThat(a -> "PERIOD_MANUALLY_OPENED".equals(a.getAction())
                && "张老师".equals(a.getActorName())
                && a.getDetail().contains("status=NOT_OPENED")
                && a.getDetail().contains("status=OPEN")));
    }

    @Test void manualCloseStopsWritesAndCannotBeReopened() {
        var p = period(PeriodStatus.OPEN);
        when(periods.lockById(10L)).thenReturn(Optional.of(p));
        var service = service(adminAccess());

        service.close(10L);

        assertEquals(PeriodStatus.CLOSED, p.getStatus());
        assertNotNull(p.getClosedAt());
        verify(events).publishEvent(
                new EvaluationChangedEvent(10L, null, EvaluationChangedEvent.Kind.PERIOD_CLOSED));
        assertThrows(BizException.class, () -> service.open(10L));
        assertThrows(BizException.class, () -> service.extend(10L, Instant.now().plusSeconds(600)));
    }

    @Test void extendingDeadlineKeepsOpenAndRecordsBeforeAndAfter() {
        var p = period(PeriodStatus.OPEN);
        var oldClose = p.getCloseAt();
        when(periods.lockById(10L)).thenReturn(Optional.of(p));

        var newClose = oldClose.plusSeconds(3600);
        service(adminAccess()).extend(10L, newClose);

        assertEquals(newClose, p.getCloseAt());
        assertEquals(PeriodStatus.OPEN, p.getStatus());
        verify(audits).save(argThat(a -> "PERIOD_EXTENDED".equals(a.getAction())
                && a.getDetail().contains("->")));
    }

    @Test void cancelledScheduledOpenLeavesPeriodManualOnly() {
        var p = period(PeriodStatus.NOT_OPENED);
        when(periods.lockById(10L)).thenReturn(Optional.of(p));

        service(adminAccess()).cancelScheduledOpen(10L);

        assertNull(p.getOpenAt());
        verify(audits).save(argThat(a -> "PERIOD_SCHEDULE_CANCELLED".equals(a.getAction())));
    }

    @Test void closedPeriodRejectsEditsAndReminderValidationRejectsOutOfRange() {
        var p = period(PeriodStatus.CLOSED);
        when(periods.lockById(10L)).thenReturn(Optional.of(p));
        var service = service(adminAccess());

        assertThrows(BizException.class, () -> service.savePeriod(10L,
                new EvaluationPeriodService.PeriodInput("2026-2027", "软件工程一班", null,
                        Instant.now().plusSeconds(3600), 24, false)));
        assertThrows(BizException.class, () -> service.savePeriod(null,
                new EvaluationPeriodService.PeriodInput("2026-2027", "新班级", null,
                        Instant.now().plusSeconds(3600), 200, false)));
        verify(periods, never()).save(any());
    }
}
