package com.example.one_stop_network.evaluation.material;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.submission.EvaluationSubmissionService;
import com.example.one_stop_network.evaluation.submission.SubmissionDeletingEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.time.Instant;
import java.util.List;

@Service
public class EvaluationMaterialService {
    public record View(Long id, Long submissionId, String filename, String contentType, int size, Instant createdAt) {
        static View from(EvaluationMaterial item) {
            return new View(item.getId(), item.getSubmissionId(), item.getFilename(), item.getContentType(), item.getContent().length, item.getCreatedAt());
        }
    }
    private final EvaluationMaterialRepository repository;
    private final EvaluationSubmissionService submissions;
    private final MaterialWatermarker watermarker;
    public EvaluationMaterialService(EvaluationMaterialRepository repository, EvaluationSubmissionService submissions, MaterialWatermarker watermarker) {
        this.repository = repository; this.submissions = submissions; this.watermarker = watermarker;
    }
    @Transactional
    public View upload(Long submissionId, MultipartFile file) {
        submissions.requireWritableSubmission(submissionId);
        if (file == null || file.isEmpty() || file.getSize() > 10 * 1024 * 1024)
            throw BizException.badRequest("材料大小应在 1 字节至 10MB 之间");
        try {
            var result = watermarker.apply(file.getBytes(), "EVALUATION / Submission " + submissionId + " / " + Instant.now());
            if (result.bytes().length > 20 * 1024 * 1024) throw BizException.badRequest("水印处理后材料超过 20MB");
            var material = repository.save(new EvaluationMaterial(submissionId, "material-" + submissionId + result.extension(), result));
            submissions.materialChanged(submissionId, "MATERIAL_UPLOAD", "materialId=" + material.getId());
            return View.from(material);
        } catch (IOException ex) { throw BizException.badRequest("读取上传材料失败"); }
    }
    @Transactional(readOnly = true)
    public List<View> list(Long submissionId) {
        submissions.requireReadableSubmission(submissionId);
        return repository.findBySubmissionIdOrderByIdAsc(submissionId).stream().map(View::from).toList();
    }
    @Transactional(readOnly = true)
    public EvaluationMaterial preview(Long id) {
        var material = repository.findById(id).orElseThrow(() -> BizException.notFound("材料"));
        submissions.requireReadableSubmission(material.getSubmissionId());
        return material;
    }
    @Transactional
    public void delete(Long id) {
        var material = repository.findById(id).orElseThrow(() -> BizException.notFound("材料"));
        submissions.requireWritableSubmission(material.getSubmissionId());
        repository.delete(material);
        submissions.materialChanged(material.getSubmissionId(), "MATERIAL_DELETE", "materialId=" + id);
    }
    @EventListener
    public void onSubmissionDeleted(SubmissionDeletingEvent event) {
        repository.deleteBySubmissionId(event.submissionId());
    }
}
