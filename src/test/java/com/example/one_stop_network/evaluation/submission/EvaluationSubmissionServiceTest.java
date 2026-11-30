package com.example.one_stop_network.evaluation.submission;

import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.domain.*;
import com.example.one_stop_network.evaluation.material.EvaluationMaterialRepository;
import com.example.one_stop_network.evaluation.repository.*;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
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
    @Test void rejectionReturnInvalidAndDuplicateNeedAReasonAndCannotCarryScore() {
        for(var status:List.of(ReviewStatus.REJECTED,ReviewStatus.RETURNED,ReviewStatus.INVALID,ReviewStatus.DUPLICATE)) {
            assertThrows(BizException.class,()->EvaluationSubmissionService.validateReview(new EvaluationSubmissionService.ReviewInput(status,null," ")));
            assertThrows(BizException.class,()->EvaluationSubmissionService.validateReview(new EvaluationSubmissionService.ReviewInput(status,BigDecimal.ONE,"reason")));
            assertDoesNotThrow(()->EvaluationSubmissionService.validateReview(new EvaluationSubmissionService.ReviewInput(status,null,"人工核对理由")));
        }
        // 只选择预设原因也视为已填写理由；重复申报仍必须补充具体判定依据。
        assertDoesNotThrow(()->EvaluationSubmissionService.validateReview(new EvaluationSubmissionService.ReviewInput(ReviewStatus.REJECTED,null,null,null,List.of("MATERIAL_UNCLEAR"),null)));
        assertThrows(BizException.class,()->EvaluationSubmissionService.validateReview(new EvaluationSubmissionService.ReviewInput(ReviewStatus.DUPLICATE,null,null,null,List.of("DUPLICATE_SUBMISSION"),null)));
        assertThrows(BizException.class,()->EvaluationSubmissionService.validateReview(new EvaluationSubmissionService.ReviewInput(ReviewStatus.REJECTED,null,null,null,List.of("NOT_A_REASON"),null)));
    }
    @Test void archivedAlwaysBlocksButFrozenOnlyBlocksStudentWrites() {
        var p=period();var s=student();p.setArchived(true);
        assertThrows(BizException.class,()->EvaluationSubmissionService.writable(p,s,false));
        p.setArchived(false);s.setGraduatedFrozen(true);
        // 冻结只拦截学生侧申报写入；冻结前在途申报仍必须允许审核人继续审核。
        assertThrows(BizException.class,()->EvaluationSubmissionService.writable(p,s,true));
        assertDoesNotThrow(()->EvaluationSubmissionService.writable(p,s,false));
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
    @Test void resubmissionKeepsPreviousRejectionAndAppendsNewTransition() {
        var students=mock(EvaluationStudentRepository.class);var periods=mock(EvaluationPeriodRepository.class);
        var submissions=mock(EvaluationSubmissionRepository.class);var audits=mock(EvaluationAuditRepository.class);
        var transitions=mock(EvaluationSubmissionTransitionRepository.class);
        var events=mock(ApplicationEventPublisher.class);
        var access=new EvaluationAccess(()->new CurrentUser(7L,"s","s",Set.of("ROLE_STUDENT")));
        var service=newService(students,periods,submissions,audits,transitions,access,events);
        var row=new EvaluationSubmission();row.setId(9L);row.setStudentId(1L);row.setPeriodId(2L);
        row.setStatus(ReviewStatus.REJECTED);row.setRejectionReason("材料不清晰：证书缺页");
        row.setRejectionReasonCodes("MATERIAL_UNCLEAR");row.setReviewerId(4L);row.setReviewedAt(Instant.now());
        when(students.findById(1L)).thenReturn(Optional.of(student()));
        when(periods.lockById(2L)).thenReturn(Optional.of(period()));
        when(submissions.findById(9L)).thenReturn(Optional.of(row));
        service.saveSubmission(9L,new EvaluationSubmissionService.SubmissionInput(1L,2L,EvaluationCategory.MORAL,"new title","latest"));
        assertEquals("latest",row.getDescription());assertEquals(ReviewStatus.PENDING,row.getStatus());
        assertNull(row.getApprovedScore());
        // 原驳回理由与审核人保留为学生可见的“上次审核意见”，完整历史另行写入流转日志。
        assertEquals("材料不清晰：证书缺页",row.getRejectionReason());
        assertEquals(4L,row.getReviewerId());
        var captor=ArgumentCaptor.forClass(EvaluationSubmissionTransition.class);
        verify(transitions).save(captor.capture());
        assertEquals(ReviewStatus.REJECTED,captor.getValue().getFromStatus());
        assertEquals(ReviewStatus.PENDING,captor.getValue().getToStatus());
        assertEquals(SubmissionTransitionAction.RESUBMIT,captor.getValue().getAction());
        verify(audits).save(any(EvaluationAudit.class));
        verify(events).publishEvent(new EvaluationChangedEvent(2L,1L,EvaluationChangedEvent.Kind.STUDENT_CHANGED));
    }
    @Test void duplicateHintWarnsAboutSameCategoryWithoutBlocking() {
        var students=mock(EvaluationStudentRepository.class);var periods=mock(EvaluationPeriodRepository.class);
        var submissions=mock(EvaluationSubmissionRepository.class);var audits=mock(EvaluationAuditRepository.class);
        var access=new EvaluationAccess(()->new CurrentUser(7L,"s","s",Set.of("ROLE_STUDENT")));
        var service=newService(students,periods,submissions,audits,mock(EvaluationSubmissionTransitionRepository.class),access,mock(ApplicationEventPublisher.class));
        when(students.findById(1L)).thenReturn(Optional.of(student()));
        when(periods.findById(2L)).thenReturn(Optional.of(period()));
        var existing=new EvaluationSubmission();existing.setId(8L);existing.setStudentId(1L);existing.setPeriodId(2L);
        existing.setCategory(EvaluationCategory.MORAL);existing.setTitle(" 志愿 服务 ");existing.setStatus(ReviewStatus.PENDING);existing.setUpdatedAt(Instant.now());
        when(submissions.findActiveByPeriodIdAndStudentId(2L,1L)).thenReturn(List.of(existing));
        var hint=service.duplicateHint(1L,2L,EvaluationCategory.MORAL,"志愿服务",null);
        assertTrue(hint.duplicate());assertEquals(8L,hint.candidates().get(0).id());
        assertTrue(hint.message().contains("在审记录"));
    }
    @Test void duplicateReviewForcesStandardReasonAndKeepsRetainedReference() {
        var students=mock(EvaluationStudentRepository.class);var periods=mock(EvaluationPeriodRepository.class);
        var submissions=mock(EvaluationSubmissionRepository.class);var audits=mock(EvaluationAuditRepository.class);
        var transitions=mock(EvaluationSubmissionTransitionRepository.class);
        var access=new EvaluationAccess(()->new CurrentUser(7L,"t","t",Set.of("ROLE_TEACHER")));
        var events=mock(ApplicationEventPublisher.class);
        var service=newService(students,periods,submissions,audits,transitions,access,events);
        var row=pendingRow(9L);var retained=pendingRow(8L);retained.setStatus(ReviewStatus.APPROVED);
        when(students.findById(1L)).thenReturn(Optional.of(student()));
        when(periods.lockById(2L)).thenReturn(Optional.of(period()));
        when(submissions.findById(9L)).thenReturn(Optional.of(row));
        when(submissions.findById(8L)).thenReturn(Optional.of(retained));
        service.review(9L,new EvaluationSubmissionService.ReviewInput(ReviewStatus.DUPLICATE,null,"同一活动重复提交",8L));
        assertEquals(ReviewStatus.DUPLICATE,row.getStatus());assertEquals(8L,row.getDuplicateOfId());
        assertTrue(row.getRejectionReason().startsWith("重复申报，不予计分：同一活动重复提交"));
        var auditCaptor=ArgumentCaptor.forClass(EvaluationAudit.class);
        verify(audits).save(auditCaptor.capture());
        assertEquals("DUPLICATE_MARKED",auditCaptor.getValue().getAction());
        assertTrue(auditCaptor.getValue().getDetail().contains("保留申报=#8"));
        assertTrue(auditCaptor.getValue().getDetail().contains("内容快照="));
        var transitionCaptor=ArgumentCaptor.forClass(EvaluationSubmissionTransition.class);
        verify(transitions).save(transitionCaptor.capture());
        assertEquals(SubmissionTransitionAction.MARK_DUPLICATE,transitionCaptor.getValue().getAction());
        assertEquals(ReviewStatus.PENDING,transitionCaptor.getValue().getFromStatus());
        assertEquals(ReviewStatus.DUPLICATE,transitionCaptor.getValue().getToStatus());
    }
    @Test void presetReasonsAndSupplementAreComposedIntoStudentVisibleReason() {
        var students=mock(EvaluationStudentRepository.class);var periods=mock(EvaluationPeriodRepository.class);
        var submissions=mock(EvaluationSubmissionRepository.class);var audits=mock(EvaluationAuditRepository.class);
        var transitions=mock(EvaluationSubmissionTransitionRepository.class);
        var access=new EvaluationAccess(()->new CurrentUser(7L,"t","t",Set.of("ROLE_TEACHER")));
        var service=newService(students,periods,submissions,audits,transitions,access,mock(ApplicationEventPublisher.class));
        var row=pendingRow(9L);
        when(students.findById(1L)).thenReturn(Optional.of(student()));
        when(periods.lockById(2L)).thenReturn(Optional.of(period()));
        when(submissions.findById(9L)).thenReturn(Optional.of(row));
        service.review(9L,new EvaluationSubmissionService.ReviewInput(ReviewStatus.REJECTED,null,"证书缺页",
                null,List.of("MATERIAL_UNCLEAR","OTHER"),"请补齐扫描件"));
        assertEquals("材料不清晰；其他：证书缺页",row.getRejectionReason());
        assertEquals("MATERIAL_UNCLEAR,OTHER",row.getRejectionReasonCodes());
        var captor=ArgumentCaptor.forClass(EvaluationSubmissionTransition.class);
        verify(transitions).save(captor.capture());
        assertEquals(SubmissionTransitionAction.REJECT,captor.getValue().getAction());
        assertEquals("材料不清晰；其他：证书缺页",captor.getValue().getReason());
        assertEquals("请补齐扫描件",captor.getValue().getRemark());
    }
    @Test void approvedRecordCanBeInvalidatedWithAReasonWithoutRewritingHistory() {
        var students=mock(EvaluationStudentRepository.class);var periods=mock(EvaluationPeriodRepository.class);
        var submissions=mock(EvaluationSubmissionRepository.class);var audits=mock(EvaluationAuditRepository.class);
        var transitions=mock(EvaluationSubmissionTransitionRepository.class);
        var access=new EvaluationAccess(()->new CurrentUser(7L,"a","a",Set.of("ROLE_ADMIN")));
        var service=newService(students,periods,submissions,audits,transitions,access,mock(ApplicationEventPublisher.class));
        var row=pendingRow(9L);row.setStatus(ReviewStatus.APPROVED);row.setApprovedScore(BigDecimal.ONE);
        when(students.findById(1L)).thenReturn(Optional.of(student()));
        when(periods.lockById(2L)).thenReturn(Optional.of(period()));
        when(submissions.findById(9L)).thenReturn(Optional.of(row));
        service.review(9L,new EvaluationSubmissionService.ReviewInput(ReviewStatus.INVALID,null,"复核发现证书造假"));
        assertEquals(ReviewStatus.INVALID,row.getStatus());
        assertNull(row.getApprovedScore());
        var captor=ArgumentCaptor.forClass(EvaluationSubmissionTransition.class);
        verify(transitions).save(captor.capture());
        assertEquals(ReviewStatus.APPROVED,captor.getValue().getFromStatus());
        assertEquals(ReviewStatus.INVALID,captor.getValue().getToStatus());
        assertEquals(SubmissionTransitionAction.MARK_INVALID,captor.getValue().getAction());
    }
    @Test void duplicateReviewWithoutBasisOrForeignRetainedRecordIsRejected() {
        var students=mock(EvaluationStudentRepository.class);var periods=mock(EvaluationPeriodRepository.class);
        var submissions=mock(EvaluationSubmissionRepository.class);var audits=mock(EvaluationAuditRepository.class);
        var access=new EvaluationAccess(()->new CurrentUser(7L,"t","t",Set.of("ROLE_TEACHER")));
        var service=newService(students,periods,submissions,audits,mock(EvaluationSubmissionTransitionRepository.class),access,mock(ApplicationEventPublisher.class));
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
        var transitions=mock(EvaluationSubmissionTransitionRepository.class);
        var access=new EvaluationAccess(()->new CurrentUser(7L,"s","s",Set.of("ROLE_STUDENT")));
        var service=newService(students,periods,submissions,audits,transitions,access,mock(ApplicationEventPublisher.class));
        when(students.findById(1L)).thenReturn(Optional.of(student()));
        when(periods.lockById(2L)).thenReturn(Optional.of(period()));
        var existing=pendingRow(8L);existing.setCategory(EvaluationCategory.MORAL);existing.setTitle("志愿服务");
        when(submissions.findActiveByPeriodIdAndStudentId(2L,1L)).thenReturn(List.of(existing));
        service.saveSubmission(null,new EvaluationSubmissionService.SubmissionInput(1L,2L,EvaluationCategory.MORAL,"志愿服务","再次提交"));
        var captor=ArgumentCaptor.forClass(EvaluationAudit.class);
        verify(audits,atLeast(2)).save(captor.capture());
        assertTrue(captor.getAllValues().stream().anyMatch(a->"DUPLICATE_RISK_ACKNOWLEDGED".equals(a.getAction())));
        verify(transitions).save(any(EvaluationSubmissionTransition.class));
    }
    @Test void frozenStudentCannotSubmitAndNoRecordIsWritten() {
        var students=mock(EvaluationStudentRepository.class);var periods=mock(EvaluationPeriodRepository.class);
        var submissions=mock(EvaluationSubmissionRepository.class);var audits=mock(EvaluationAuditRepository.class);
        var transitions=mock(EvaluationSubmissionTransitionRepository.class);
        var access=new EvaluationAccess(()->new CurrentUser(7L,"s","s",Set.of("ROLE_STUDENT")));
        var service=newService(students,periods,submissions,audits,transitions,access,mock(ApplicationEventPublisher.class));
        var frozen=student();frozen.setGraduatedFrozen(true);frozen.setFrozenReason("2026 届毕业");
        when(students.findById(1L)).thenReturn(Optional.of(frozen));
        var ex=assertThrows(BizException.class,()->service.saveSubmission(null,
                new EvaluationSubmissionService.SubmissionInput(1L,2L,EvaluationCategory.MORAL,"志愿服务","说明")));
        assertEquals("账号已冻结，无法申报",ex.getMessage());
        assertEquals(403,ex.getCode());
        // 即使绕过前端直接调用提交接口，也不写入申报记录、流转或审计。
        verify(submissions,never()).save(any());
        verify(transitions,never()).save(any());
        verify(audits,never()).save(any());
    }
    private static EvaluationSubmissionService newService(EvaluationStudentRepository students,
            EvaluationPeriodRepository periods, EvaluationSubmissionRepository submissions,
            EvaluationAuditRepository audits, EvaluationSubmissionTransitionRepository transitions,
            EvaluationAccess access, ApplicationEventPublisher events) {
        var transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any()))
                .thenReturn(new org.springframework.transaction.support.SimpleTransactionStatus());
        return new EvaluationSubmissionService(students, periods, submissions, audits, transitions,
                mock(EvaluationMaterialRepository.class), mock(UserRepository.class), access,
                mock(com.example.one_stop_network.evaluation.audit.EvaluationAuditService.class), events,
                transactionManager);
    }
    private static EvaluationSubmission pendingRow(Long id) {
        var row=new EvaluationSubmission();row.setId(id);row.setStudentId(1L);row.setPeriodId(2L);
        row.setCategory(EvaluationCategory.MORAL);row.setTitle("志愿服务");row.setDescription("说明");row.setStatus(ReviewStatus.PENDING);
        return row;
    }
    private static EvaluationStudent student() {var s=new EvaluationStudent();s.setId(1L);s.setUserId(7L);s.setClassName("A");return s;}
    private static EvaluationPeriod period() {var p=new EvaluationPeriod();p.setId(2L);p.setClassName("A");p.setStatus(PeriodStatus.OPEN);p.setOpenAt(Instant.now().minusSeconds(60));p.setOpenedAt(Instant.now().minusSeconds(60));p.setCloseAt(Instant.now().plusSeconds(60));return p;}
}
