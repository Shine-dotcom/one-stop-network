package com.example.one_stop_network.evaluation.material;

import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.domain.EvaluationSubmission;
import com.example.one_stop_network.evaluation.repository.EvaluationPeriodRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationSubmissionRepository;
import com.example.one_stop_network.evaluation.submission.EvaluationSubmissionService;
import com.example.one_stop_network.evaluation.submission.SubmissionDeletingEvent;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EvaluationMaterialServiceTest {
    private final EvaluationMaterialRepository repository = mock(EvaluationMaterialRepository.class);
    private final EvaluationSubmissionService submissions = mock(EvaluationSubmissionService.class);
    private final WatermarkStyleService styles = mock(WatermarkStyleService.class);
    private final EvaluationStudentRepository students = mock(EvaluationStudentRepository.class);
    private final EvaluationPeriodRepository periods = mock(EvaluationPeriodRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final EvaluationSubmissionRepository submissionRepository = mock(EvaluationSubmissionRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final EvaluationMaterialService service = new EvaluationMaterialService(
            repository, submissions, styles, students, periods, submissionRepository, users,
            mock(com.example.one_stop_network.evaluation.security.EvaluationAccess.class),
            mock(com.example.one_stop_network.evaluation.audit.EvaluationAuditService.class), events);

    @Test
    void unauthorizedUploadsNeverPersistMaterials() {
        doThrow(BizException.forbidden("禁止访问")).when(submissions).requireWritableSubmission(42L);
        assertThrows(BizException.class, () -> service.upload(42L, new MockMultipartFile("file", new byte[]{1})));
        verifyNoInteractions(repository);
    }

    @Test
    void emptyFilesRejectedBeforePersisting() {
        when(submissions.requireWritableSubmission(42L)).thenReturn(new EvaluationSubmission());
        assertThrows(BizException.class, () -> service.upload(42L, new MockMultipartFile("file", new byte[0])));
        verify(repository, never()).save(any());
        verifyNoInteractions(events);
    }

    @Test
    void unsupportedFormatsRejectedWithoutPersisting() {
        when(submissions.requireWritableSubmission(42L)).thenReturn(new EvaluationSubmission());
        var file = new MockMultipartFile("file", "evil.txt", "text/plain", "<script>alert(1)</script>".getBytes());
        assertThrows(BizException.class, () -> service.upload(42L, file));
        verify(repository, never()).save(any());
        verifyNoInteractions(events);
    }

    @Test
    void processingMaterialCannotBePreviewed() {
        var material = new EvaluationMaterial(7L, "a.png", "image/png", null);
        when(repository.findById(9L)).thenReturn(Optional.of(material));
        var error = assertThrows(BizException.class, () -> service.preview(9L));
        assertEquals(409, error.getCode());
        verify(submissions).requireReadableSubmission(7L);
    }

    @Test
    void deletingSubmissionSoftDeletesItsMaterialRowsAndKeepsFiles() {
        var material = new EvaluationMaterial(42L, "a.png", "image/png", null);
        when(repository.findBySubmissionIdOrderByIdAsc(42L)).thenReturn(java.util.List.of(material));
        service.onSubmissionDeleted(new SubmissionDeletingEvent(42L, "学生撤回", 7L));
        assertTrue(material.isDeleted());
        assertEquals("随申报删除：学生撤回", material.getDeleteReason());
        verify(repository).save(material);
    }
}
