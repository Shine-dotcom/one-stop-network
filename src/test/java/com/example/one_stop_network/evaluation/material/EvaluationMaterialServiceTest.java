package com.example.one_stop_network.evaluation.material;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.submission.EvaluationSubmissionService;
import com.example.one_stop_network.evaluation.submission.SubmissionDeletingEvent;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class EvaluationMaterialServiceTest {
    private final EvaluationMaterialRepository repository = mock(EvaluationMaterialRepository.class);
    private final EvaluationSubmissionService submissions = mock(EvaluationSubmissionService.class);
    private final MaterialWatermarker watermarker = mock(MaterialWatermarker.class);
    private final EvaluationMaterialService service = new EvaluationMaterialService(repository, submissions, watermarker);
    @Test void unauthorizedUploadsNeverProcessOrPersistMaterials() {
        doThrow(BizException.forbidden("禁止访问")).when(submissions).requireWritableSubmission(42L);
        assertThrows(BizException.class, () -> service.upload(42L, new MockMultipartFile("file", new byte[]{1})));
        verifyNoInteractions(watermarker, repository);
    }
    @Test void deletingSubmissionRemovesItsMaterialRows() {
        service.onSubmissionDeleted(new SubmissionDeletingEvent(42L));
        verify(repository).deleteBySubmissionId(42L);
    }
    @Test void emptyFilesRejectedBeforeWatermarking() {
        assertThrows(BizException.class, () -> service.upload(42L, new MockMultipartFile("file", new byte[0])));
        verifyNoInteractions(watermarker, repository);
    }
}
