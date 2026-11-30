package com.example.one_stop_network.evaluation.submission;

import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.evaluation.audit.EvaluationAuditService;
import com.example.one_stop_network.evaluation.domain.*;
import com.example.one_stop_network.evaluation.material.EvaluationMaterialRepository;
import com.example.one_stop_network.evaluation.repository.*;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 批量审核：逐条独立回写、冲突条目不放行、失败明细可单独重试。 */
class EvaluationBatchReviewTest {

    @Test
    void duplicateRiskItemsAreBlockedWhileOtherItemsStillSucceed() {
        var students = mock(EvaluationStudentRepository.class);
        var periods = mock(EvaluationPeriodRepository.class);
        var submissions = mock(EvaluationSubmissionRepository.class);
        var audits = mock(EvaluationAuditRepository.class);
        var transitions = mock(EvaluationSubmissionTransitionRepository.class);
        var materials = mock(EvaluationMaterialRepository.class);
        var users = mock(UserRepository.class);
        var access = new EvaluationAccess(() -> new CurrentUser(9L, "teacher", "审核老师", Set.of("ROLE_TEACHER")));
        var tx = mock(PlatformTransactionManager.class);
        when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        var service = new EvaluationSubmissionService(students, periods, submissions, audits, transitions,
                materials, users, access, mock(EvaluationAuditService.class), mock(ApplicationEventPublisher.class), tx);

        var risky = pending(1L, 1L, "志愿服务");
        var sibling = pending(2L, 1L, "志愿服务");
        var normal = pending(3L, 2L, "学科竞赛");
        when(submissions.findById(1L)).thenReturn(Optional.of(risky));
        when(submissions.findById(2L)).thenReturn(Optional.of(sibling));
        when(submissions.findById(3L)).thenReturn(Optional.of(normal));
        when(periods.lockById(2L)).thenReturn(Optional.of(period()));
        when(students.findById(1L)).thenReturn(Optional.of(student(1L)));
        when(students.findById(2L)).thenReturn(Optional.of(student(2L)));
        when(submissions.findActiveByPeriodIdAndStudentId(2L, 1L)).thenReturn(List.of(risky, sibling));
        when(submissions.findActiveByPeriodIdAndStudentId(2L, 2L)).thenReturn(List.of(normal));
        when(materials.findActiveBySubmissionId(anyLong())).thenReturn(List.of());

        var result = service.batchReview(new EvaluationSubmissionService.BatchReviewInput(
                List.of(1L, 3L),
                new EvaluationSubmissionService.ReviewInput(ReviewStatus.APPROVED, BigDecimal.ONE, null)));

        assertEquals(2, result.total());
        assertEquals(1, result.successCount());
        assertEquals(1, result.failureCount());
        assertEquals(List.of(3L), result.successIds());
        assertEquals(1L, result.failures().get(0).id());
        assertTrue(result.failures().get(0).reason().contains("人工逐条"));
        // 失败条目保持原状；成功条目独立回写。
        assertEquals(ReviewStatus.PENDING, risky.getStatus());
        assertEquals(ReviewStatus.APPROVED, normal.getStatus());
        assertEquals(BigDecimal.ONE, normal.getApprovedScore());
        verify(submissions).save(normal);
        verify(submissions, never()).save(risky);
    }

    @Test
    void singleFailureDoesNotPreventFollowingItemsFromBeingProcessed() {
        var students = mock(EvaluationStudentRepository.class);
        var periods = mock(EvaluationPeriodRepository.class);
        var submissions = mock(EvaluationSubmissionRepository.class);
        var audits = mock(EvaluationAuditRepository.class);
        var transitions = mock(EvaluationSubmissionTransitionRepository.class);
        var materials = mock(EvaluationMaterialRepository.class);
        var access = new EvaluationAccess(() -> new CurrentUser(9L, "teacher", "审核老师", Set.of("ROLE_TEACHER")));
        var tx = mock(PlatformTransactionManager.class);
        when(tx.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        var service = new EvaluationSubmissionService(students, periods, submissions, audits, transitions,
                materials, mock(UserRepository.class), access, mock(EvaluationAuditService.class),
                mock(ApplicationEventPublisher.class), tx);

        var first = pending(1L, 1L, "甲");
        var second = pending(2L, 2L, "乙");
        when(submissions.findById(1L)).thenReturn(Optional.of(first));
        when(submissions.findById(2L)).thenReturn(Optional.of(second));
        // 第一条所在周期不存在，单条失败；第二条仍应处理成功。
        when(periods.lockById(2L)).thenReturn(Optional.of(period()));
        first.setPeriodId(3L);
        second.setPeriodId(2L);
        when(students.findById(1L)).thenReturn(Optional.of(student(1L)));
        when(students.findById(2L)).thenReturn(Optional.of(student(2L)));
        when(submissions.findActiveByPeriodIdAndStudentId(2L, 2L)).thenReturn(List.of(second));
        when(materials.findActiveBySubmissionId(anyLong())).thenReturn(List.of());

        var result = service.batchReview(new EvaluationSubmissionService.BatchReviewInput(
                List.of(1L, 2L),
                new EvaluationSubmissionService.ReviewInput(ReviewStatus.APPROVED, BigDecimal.ONE, null)));

        assertEquals(1, result.successCount());
        assertEquals(1, result.failureCount());
        assertEquals(2L, result.successIds().get(0));
        assertEquals(ReviewStatus.APPROVED, second.getStatus());
        assertEquals(ReviewStatus.PENDING, first.getStatus());
    }

    private static EvaluationSubmission pending(Long id, Long studentId, String title) {
        var row = new EvaluationSubmission();
        row.setId(id);
        row.setStudentId(studentId);
        row.setPeriodId(2L);
        row.setCategory(EvaluationCategory.MORAL);
        row.setTitle(title);
        row.setStatus(ReviewStatus.PENDING);
        return row;
    }

    private static EvaluationStudent student(Long id) {
        var student = new EvaluationStudent();
        student.setId(id);
        student.setUserId(id + 100);
        student.setClassName("A");
        return student;
    }

    private static EvaluationPeriod period() {
        return period(2L, 1L);
    }

    private static EvaluationPeriod period(Long id, Long classStudent) {
        var period = new EvaluationPeriod();
        period.setId(id);
        period.setClassName("A");
        period.setStatus(PeriodStatus.OPEN);
        period.setOpenAt(Instant.now().minusSeconds(60));
        period.setOpenedAt(Instant.now().minusSeconds(60));
        period.setCloseAt(Instant.now().plusSeconds(60));
        return period;
    }
}
