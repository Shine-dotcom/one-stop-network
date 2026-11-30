package com.example.one_stop_network.evaluation.submission;

import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.domain.*;
import com.example.one_stop_network.evaluation.repository.*;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EvaluationSubmissionServiceTest {
    @Test void signedManualScoresAreAcceptedWithoutApplyingPolicyRules() {
        assertDoesNotThrow(()->EvaluationSubmissionService.validateReview(new EvaluationSubmissionService.ReviewInput(ReviewStatus.APPROVED,new BigDecimal("-12.5000"),null)));
        assertThrows(BizException.class,()->EvaluationSubmissionService.validateReview(new EvaluationSubmissionService.ReviewInput(ReviewStatus.APPROVED,null,null)));
        assertThrows(BizException.class,()->EvaluationSubmissionService.validateReview(new EvaluationSubmissionService.ReviewInput(ReviewStatus.APPROVED,new BigDecimal("1.00001"),null)));
    }
    @Test void rejectionAndDuplicateNeedAnExplanationAndCannotCarryScore() {
        for(var status:List.of(ReviewStatus.REJECTED,ReviewStatus.DUPLICATE)) {
            assertThrows(BizException.class,()->EvaluationSubmissionService.validateReview(new EvaluationSubmissionService.ReviewInput(status,null," ")));
            assertThrows(BizException.class,()->EvaluationSubmissionService.validateReview(new EvaluationSubmissionService.ReviewInput(status,BigDecimal.ONE,"reason")));
            assertDoesNotThrow(()->EvaluationSubmissionService.validateReview(new EvaluationSubmissionService.ReviewInput(status,null,"人工核对理由")));
        }
    }
    @Test void archivedAndGraduatedAlwaysBlockWritesIncludingReview() {
        var p=period();var s=student();p.setArchived(true);
        assertThrows(BizException.class,()->EvaluationSubmissionService.writable(p,s,false));
        p.setArchived(false);s.setGraduatedFrozen(true);
        assertThrows(BizException.class,()->EvaluationSubmissionService.writable(p,s,false));
    }
    @Test void closedWindowBlocksStudentButAllowsReviewUntilArchive() {
        var p=period();var s=student();p.setCloseAt(Instant.now().minusSeconds(1));
        assertThrows(BizException.class,()->EvaluationSubmissionService.writable(p,s,true));
        assertDoesNotThrow(()->EvaluationSubmissionService.writable(p,s,false));
    }
    @Test void studentCannotReadOrEditAnotherStudentsData() {
        var access=new EvaluationAccess(()->new CurrentUser(7L,"s","s",Set.of("ROLE_STUDENT")));
        assertThrows(BizException.class,()->access.requireReadable(8L));
        assertThrows(BizException.class,()->access.requireOwnerOrAdmin(8L));
        assertThrows(BizException.class,access::requireReviewer);
        assertDoesNotThrow(()->access.requireReadable(7L));
    }
    @Test void lastSaveOverwritesAndInvalidatesPreviousApprovalAndPublishesChange() {
        var students=mock(EvaluationStudentRepository.class);var periods=mock(EvaluationPeriodRepository.class);
        var submissions=mock(EvaluationSubmissionRepository.class);var audits=mock(EvaluationAuditRepository.class);
        var events=mock(ApplicationEventPublisher.class);
        var access=new EvaluationAccess(()->new CurrentUser(7L,"s","s",Set.of("ROLE_STUDENT")));
        var service=new EvaluationSubmissionService(students,periods,submissions,audits,mock(UserRepository.class),access,events);
        var row=new EvaluationSubmission();row.setId(9L);row.setStudentId(1L);row.setPeriodId(2L);
        row.setStatus(ReviewStatus.APPROVED);row.setApprovedScore(BigDecimal.TEN);row.setReviewerId(4L);row.setReviewedAt(Instant.now());
        when(students.findById(1L)).thenReturn(Optional.of(student()));
        when(periods.lockById(2L)).thenReturn(Optional.of(period()));
        when(submissions.findById(9L)).thenReturn(Optional.of(row));
        service.saveSubmission(9L,new EvaluationSubmissionService.SubmissionInput(1L,2L,EvaluationCategory.MORAL,"new title","latest"));
        assertEquals("latest",row.getDescription());assertEquals(ReviewStatus.PENDING,row.getStatus());
        assertNull(row.getApprovedScore());assertNull(row.getReviewerId());assertNull(row.getReviewedAt());
        verify(audits).save(any(EvaluationAudit.class));
        verify(events).publishEvent(new EvaluationChangedEvent(2L,1L,EvaluationChangedEvent.Kind.STUDENT_CHANGED));
    }
    @Test void duplicateHintWarnsAboutSameCategoryWithoutBlocking() {
        var students=mock(EvaluationStudentRepository.class);var periods=mock(EvaluationPeriodRepository.class);
        var submissions=mock(EvaluationSubmissionRepository.class);var audits=mock(EvaluationAuditRepository.class);
        var access=new EvaluationAccess(()->new CurrentUser(7L,"s","s",Set.of("ROLE_STUDENT")));
        var service=new EvaluationSubmissionService(students,periods,submissions,audits,mock(UserRepository.class),access,mock(ApplicationEventPublisher.class));
        when(students.findById(1L)).thenReturn(Optional.of(student()));
        when(periods.findById(2L)).thenReturn(Optional.of(period()));
        var existing=new EvaluationSubmission();existing.setId(8L);existing.setStudentId(1L);existing.setPeriodId(2L);
        existing.setCategory(EvaluationCategory.MORAL);existing.setTitle(" 志愿 服务 ");existing.setStatus(ReviewStatus.PENDING);existing.setUpdatedAt(Instant.now());
        when(submissions.findByPeriodIdAndStudentId(2L,1L)).thenReturn(List.of(existing));
        var hint=service.duplicateHint(1L,2L,EvaluationCategory.MORAL,"志愿服务",null);
        assertTrue(hint.duplicate());assertEquals(8L,hint.candidates().get(0).id());
        assertTrue(hint.message().contains("在审记录"));
    }
    @Test void duplicateReviewForcesStandardReasonAndKeepsRetainedReference() {
        var students=mock(EvaluationStudentRepository.class);var periods=mock(EvaluationPeriodRepository.class);
        var submissions=mock(EvaluationSubmissionRepository.class);var audits=mock(EvaluationAuditRepository.class);
        var access=new EvaluationAccess(()->new CurrentUser(7L,"t","t",Set.of("ROLE_TEACHER")));
        var events=mock(ApplicationEventPublisher.class);
        var service=new EvaluationSubmissionService(students,periods,submissions,audits,mock(UserRepository.class),access,events);
        var row=pendingRow(9L);var retained=pendingRow(8L);retained.setStatus(ReviewStatus.APPROVED);
        when(students.findById(1L)).thenReturn(Optional.of(student()));
        when(periods.lockById(2L)).thenReturn(Optional.of(period()));
        when(submissions.findById(9L)).thenReturn(Optional.of(row));
        when(submissions.findById(8L)).thenReturn(Optional.of(retained));
        service.review(9L,new EvaluationSubmissionService.ReviewInput(ReviewStatus.DUPLICATE,null,"同一活动重复提交",8L));
        assertEquals(ReviewStatus.DUPLICATE,row.getStatus());assertEquals(8L,row.getDuplicateOfId());
        assertTrue(row.getRejectionReason().startsWith("重复申报，不予计分：同一活动重复提交"));
        var captor=org.mockito.ArgumentCaptor.forClass(EvaluationAudit.class);
        verify(audits).save(captor.capture());
        assertEquals("DUPLICATE_MARKED",captor.getValue().getAction());
        assertTrue(captor.getValue().getDetail().contains("保留申报=#8"));
        assertTrue(captor.getValue().getDetail().contains("内容快照="));
    }
    @Test void duplicateReviewWithoutBasisOrForeignRetainedRecordIsRejected() {
        var students=mock(EvaluationStudentRepository.class);var periods=mock(EvaluationPeriodRepository.class);
        var submissions=mock(EvaluationSubmissionRepository.class);var audits=mock(EvaluationAuditRepository.class);
        var access=new EvaluationAccess(()->new CurrentUser(7L,"t","t",Set.of("ROLE_TEACHER")));
        var service=new EvaluationSubmissionService(students,periods,submissions,audits,mock(UserRepository.class),access,mock(ApplicationEventPublisher.class));
        var row=pendingRow(9L);var foreign=pendingRow(8L);foreign.setStudentId(2L);
        when(students.findById(1L)).thenReturn(Optional.of(student()));
        when(periods.lockById(2L)).thenReturn(Optional.of(period()));
        when(submissions.findById(9L)).thenReturn(Optional.of(row));
        when(submissions.findById(8L)).thenReturn(Optional.of(foreign));
        assertThrows(BizException.class,()->service.review(9L,new EvaluationSubmissionService.ReviewInput(ReviewStatus.DUPLICATE,null,"重复申报，不予计分：",8L)));
        assertThrows(BizException.class,()->service.review(9L,new EvaluationSubmissionService.ReviewInput(ReviewStatus.DUPLICATE,null,"同一活动",8L)));
    }
    @Test void newSubmissionRecordsSoftReminderInAuditButStillPersists() {
        var students=mock(EvaluationStudentRepository.class);var periods=mock(EvaluationPeriodRepository.class);
        var submissions=mock(EvaluationSubmissionRepository.class);var audits=mock(EvaluationAuditRepository.class);
        var access=new EvaluationAccess(()->new CurrentUser(7L,"s","s",Set.of("ROLE_STUDENT")));
        var service=new EvaluationSubmissionService(students,periods,submissions,audits,mock(UserRepository.class),access,mock(ApplicationEventPublisher.class));
        when(students.findById(1L)).thenReturn(Optional.of(student()));
        when(periods.lockById(2L)).thenReturn(Optional.of(period()));
        var existing=pendingRow(8L);existing.setCategory(EvaluationCategory.MORAL);existing.setTitle("志愿服务");
        when(submissions.findByPeriodIdAndStudentId(2L,1L)).thenReturn(List.of(existing));
        service.saveSubmission(null,new EvaluationSubmissionService.SubmissionInput(1L,2L,EvaluationCategory.MORAL,"志愿服务","再次提交"));
        var captor=org.mockito.ArgumentCaptor.forClass(EvaluationAudit.class);
        verify(audits,atLeast(2)).save(captor.capture());
        assertTrue(captor.getAllValues().stream().anyMatch(a->"DUPLICATE_RISK_ACKNOWLEDGED".equals(a.getAction())));
    }
    private static EvaluationSubmission pendingRow(Long id) {
        var row=new EvaluationSubmission();row.setId(id);row.setStudentId(1L);row.setPeriodId(2L);
        row.setCategory(EvaluationCategory.MORAL);row.setTitle("志愿服务");row.setDescription("说明");row.setStatus(ReviewStatus.PENDING);
        return row;
    }
    private static EvaluationStudent student() {var s=new EvaluationStudent();s.setId(1L);s.setUserId(7L);s.setClassName("A");return s;}
    private static EvaluationPeriod period() {var p=new EvaluationPeriod();p.setId(2L);p.setClassName("A");p.setStatus(PeriodStatus.OPEN);p.setOpenAt(Instant.now().minusSeconds(60));p.setOpenedAt(Instant.now().minusSeconds(60));p.setCloseAt(Instant.now().plusSeconds(60));return p;}
}
