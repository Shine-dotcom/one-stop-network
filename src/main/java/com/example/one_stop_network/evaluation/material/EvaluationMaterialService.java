package com.example.one_stop_network.evaluation.material;

import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.*;
import com.example.one_stop_network.evaluation.domain.EvaluationSubmission;
import com.example.one_stop_network.evaluation.domain.ReviewStatus;
import com.example.one_stop_network.evaluation.repository.EvaluationPeriodRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationSubmissionRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.evaluation.submission.EvaluationSubmissionService;
import com.example.one_stop_network.evaluation.submission.SubmissionDeletingEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
public class EvaluationMaterialService {
    private static final long MAX_BYTES = 10L * 1024 * 1024;
    private static final int MAX_PER_SUBMISSION = 20;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter SUBMITTED_AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public record View(Long id, Long submissionId, String filename, String contentType, int size,
                       MaterialStatus status, String failureReason, Instant createdAt,
                       boolean overwritten, Double similarity,
                       Long duplicateSubmissionId, Long duplicateMaterialId, Double duplicateSimilarity) {
        static View from(EvaluationMaterial item, boolean overwritten, Double similarity) {
            return new View(item.getId(), item.getSubmissionId(), item.getFilename(), item.getContentType(),
                    item.getSize() == null ? 0 : item.getSize(), item.getStatus(), item.getFailureReason(),
                    item.getCreatedAt(), overwritten, similarity, item.getDuplicateSubmissionId(),
                    item.getDuplicateMaterialId(), item.getDuplicateSimilarity());
        }
    }

    private record FileKind(String extension, String contentType) {}
    private record Match(EvaluationMaterial material, double similarity) {}
    private record Evidence(Long submissionId, Long materialId, double similarity) {}

    private final EvaluationMaterialRepository repository;
    private final EvaluationSubmissionService submissions;
    private final WatermarkStyleService styles;
    private final EvaluationStudentRepository students;
    private final EvaluationPeriodRepository periods;
    private final EvaluationSubmissionRepository submissionRepository;
    private final UserRepository users;
    private final EvaluationAccess access;
    private final EvaluationAuditService auditLog;
    private final ApplicationEventPublisher events;

    @Value("${evaluation.material.duplicate-threshold:0.95}")
    private double duplicateThreshold = EvaluationImageSimilarity.DEFAULT_THRESHOLD;

    public EvaluationMaterialService(EvaluationMaterialRepository repository, EvaluationSubmissionService submissions,
                                     WatermarkStyleService styles, EvaluationStudentRepository students,
                                     EvaluationPeriodRepository periods, EvaluationSubmissionRepository submissionRepository,
                                     UserRepository users, EvaluationAccess access, EvaluationAuditService auditLog,
                                     ApplicationEventPublisher events) {
        this.repository = repository;
        this.submissions = submissions;
        this.styles = styles;
        this.students = students;
        this.periods = periods;
        this.submissionRepository = submissionRepository;
        this.users = users;
        this.access = access;
        this.auditLog = auditLog;
        this.events = events;
    }

    /**
     * 上传材料：立即返回 PROCESSING 记录，事务提交后异步叠加水印。
     * 原始无水印字节不落库；失败时材料状态为 FAILED，学生端提示重新上传。
     *
     * <p>图片会先算感知指纹：同一申报内近似图片原地覆盖，跨申报近似图片只登记比对线索，
     * 不拦截提交、不删除任何一方材料。</p>
     */
    @Transactional
    public View upload(Long submissionId, MultipartFile file) {
        EvaluationSubmission submission = submissions.requireWritableSubmission(submissionId);
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES)
            throw BizException.badRequest("材料大小应在 1 字节至 10MB 之间");
        if (repository.countActiveBySubmissionId(submissionId) >= MAX_PER_SUBMISSION)
            throw BizException.badRequest("单个申报最多上传 " + MAX_PER_SUBMISSION + " 份材料");

        byte[] original;
        try {
            original = file.getBytes();
        } catch (IOException ex) {
            throw BizException.badRequest("读取上传材料失败");
        }
        FileKind kind = detectKind(original);
        String fingerprint = kind.contentType().startsWith("image/") ? EvaluationImageSimilarity.fingerprint(original) : null;
        WatermarkStyle style = styles.current();
        WatermarkClient.Content content = buildContent(submission, style, Instant.now());
        String filename = filenameOf(file.getOriginalFilename(), kind);

        Match match = fingerprint == null ? null : findSimilarInSubmission(submissionId, fingerprint);
        EvaluationMaterial material;
        boolean overwritten = false;
        Double similarity = null;
        if (match != null) {
            material = match.material();
            var before = AuditSnapshots.material(material);
            material.beginReplace(filename, kind.contentType(), fingerprint);
            repository.save(material);
            var after = AuditSnapshots.material(material);
            overwritten = true;
            similarity = match.similarity();
            submissions.materialChanged(submissionId, "MATERIAL_OVERWRITTEN",
                    "materialId=" + material.getId() + " similarity=" + percent(match.similarity())
                            + " 同申报内重复上传，覆盖旧图并重置审核");
            auditLog.record(AuditEntry.of(AuditOperation.MATERIAL_OVERWRITTEN)
                    .object(AuditObjectType.MATERIAL, material.getId())
                    .submission(submissionId).student(submission.getStudentId()).period(submission.getPeriodId())
                    .before(AuditSnapshots.json(before)).after(AuditSnapshots.json(after))
                    .changes(AuditSnapshots.diff(before, after))
                    .reason("同一申报内相似度 " + percent(match.similarity()) + "，覆盖旧图并重置审核"));
        } else {
            material = new EvaluationMaterial(submissionId, filename, kind.contentType(), fingerprint);
            Evidence evidence = fingerprint == null ? null : findCrossSubmissionEvidence(submission, fingerprint);
            if (evidence != null) {
                material.setDuplicateEvidence(evidence.submissionId(), evidence.materialId(), evidence.similarity());
            }
            repository.save(material);
            submissions.materialChanged(submissionId, "MATERIAL_UPLOAD", "materialId=" + material.getId() + " pending watermark");
            auditLog.record(AuditEntry.of(AuditOperation.MATERIAL_UPLOADED)
                    .object(AuditObjectType.MATERIAL, material.getId())
                    .submission(submissionId).student(submission.getStudentId()).period(submission.getPeriodId())
                    .after(AuditSnapshots.json(AuditSnapshots.material(material)))
                    .reason("学生上传申报材料")
                    .remark("文件=" + filename + "；水印异步生成"));
            if (evidence != null) {
                submissions.audit(submissionId, "DUPLICATE_IMAGE_EVIDENCE",
                        "与申报 #" + evidence.submissionId() + " 材料 #" + evidence.materialId() + " 图像相似度 "
                                + percent(evidence.similarity()) + "%，保留双方原始材料，待审核人人工比对");
            }
        }
        events.publishEvent(new MaterialUploadedEvent(material.getId(), material.getUploadToken(), original,
                content, styles.toClientStyle(style)));
        return View.from(material, overwritten, similarity);
    }

    @Transactional(readOnly = true)
    public List<View> list(Long submissionId) {
        submissions.requireReadableSubmission(submissionId);
        return repository.findActiveBySubmissionId(submissionId).stream()
                .map(item -> View.from(item, false, null)).toList();
    }

    @Transactional(readOnly = true)
    public EvaluationMaterial preview(Long id) {
        EvaluationMaterial material = repository.findById(id).orElseThrow(() -> BizException.notFound("材料"));
        if (material.isDeleted()) throw BizException.notFound("材料");
        submissions.requireReadableSubmission(material.getSubmissionId());
        if (material.getStatus() == MaterialStatus.FAILED)
            throw BizException.conflict(material.getFailureReason() == null ? "材料水印生成失败，请重新上传" : material.getFailureReason());
        if (material.getStatus() != MaterialStatus.READY || material.getContent() == null || material.getContent().length == 0)
            throw BizException.conflict("材料水印正在生成，请稍后刷新预览");
        return material;
    }

    /**
     * 删除材料：仅软删除并从正常列表/预览隐藏，水印文件与元数据物理保留。
     * 删除原因必填，操作人、时间与前后快照写入独立审计日志。
     */
    /** 兼容旧接口：未提供删除原因时按“学生/管理员删除材料”留痕，仍走软删除。 */
    @Transactional
    public void delete(Long id) {
        delete(id, "删除材料");
    }

    @Transactional
    public void delete(Long id, String reason) {
        EvaluationMaterial material = repository.findById(id).orElseThrow(() -> BizException.notFound("材料"));
        if (material.isDeleted()) throw BizException.notFound("材料");
        submissions.requireWritableSubmission(material.getSubmissionId());
        String why = text(reason, 1000, "删除原因");
        var before = AuditSnapshots.material(material);
        material.softDelete(why, access.current().id(), Instant.now());
        repository.save(material);
        var after = AuditSnapshots.material(material);
        submissions.materialChanged(material.getSubmissionId(), "MATERIAL_DELETE",
                "materialId=" + id + " 软删除，原因=" + why);
        auditLog.record(AuditEntry.of(AuditOperation.DELETE_MATERIAL)
                .object(AuditObjectType.MATERIAL, id)
                .submission(material.getSubmissionId())
                .before(AuditSnapshots.json(before)).after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason(why)
                .remark("材料文件软删除，物理数据保留"));
    }

    /**
     * 申报被软删除时，级联软删除材料；不物理删除文件与历史。
     */
    @EventListener
    public void onSubmissionDeleted(SubmissionDeletingEvent event) {
        String reason = "随申报删除：" + (event.reason() == null || event.reason().isBlank() ? "申报删除" : event.reason());
        for (EvaluationMaterial material : repository.findBySubmissionIdOrderByIdAsc(event.submissionId())) {
            if (material.isDeleted()) continue;
            var before = AuditSnapshots.material(material);
            material.softDelete(reason, event.actorId(), Instant.now());
            repository.save(material);
            var after = AuditSnapshots.material(material);
            auditLog.record(AuditEntry.of(AuditOperation.DELETE_MATERIAL)
                    .object(AuditObjectType.MATERIAL, material.getId())
                    .submission(material.getSubmissionId())
                    .before(AuditSnapshots.json(before)).after(AuditSnapshots.json(after))
                    .changes(AuditSnapshots.diff(before, after))
                    .reason(reason)
                    .remark("申报软删除级联，材料文件保留"));
        }
    }

    /** 水印内容与提交记录绑定：姓名、学号、班级、学年/学期、秒级提交时间。 */
    private WatermarkClient.Content buildContent(EvaluationSubmission submission, WatermarkStyle style, Instant submittedAt) {
        var student = students.findById(submission.getStudentId())
                .orElseThrow(() -> BizException.notFound("学生"));
        var period = periods.findById(submission.getPeriodId())
                .orElseThrow(() -> BizException.notFound("申报周期"));
        String name = users.findById(student.getUserId()).map(u -> u.getDisplayName())
                .filter(value -> value != null && !value.isBlank()).orElse("未知学生");
        return new WatermarkClient.Content(name, student.getStudentNumber(), student.getClassName(),
                period.getAcademicYear(), period.getTerm(),
                SUBMITTED_AT.format(submittedAt.atZone(ZONE)), style.getExtraText());
    }

    private Match findSimilarInSubmission(Long submissionId, String fingerprint) {
        Match best = null;
        for (var material : repository.findActiveBySubmissionId(submissionId)) {
            if (!isImage(material)) continue;
            double similarity = EvaluationImageSimilarity.similarity(fingerprint, fingerprintOf(material));
            if (similarity >= duplicateThreshold && (best == null || similarity > best.similarity())) {
                best = new Match(material, similarity);
            }
        }
        return best;
    }

    private Evidence findCrossSubmissionEvidence(EvaluationSubmission current, String fingerprint) {
        Evidence best = null;
        for (var sibling : submissionRepository.findActiveByPeriodIdAndStudentId(current.getPeriodId(), current.getStudentId())) {
            if (sibling.getId().equals(current.getId()) || sibling.getCategory() != current.getCategory()) continue;
            if (sibling.getStatus() == ReviewStatus.DUPLICATE) continue;
            for (var material : repository.findActiveBySubmissionId(sibling.getId())) {
                if (!isImage(material)) continue;
                double similarity = EvaluationImageSimilarity.similarity(fingerprint, fingerprintOf(material));
                if (similarity >= duplicateThreshold && (best == null || similarity > best.similarity())) {
                    best = new Evidence(sibling.getId(), material.getId(), similarity);
                }
            }
        }
        return best;
    }

    /** 新数据直接使用上传时计算的指纹；历史数据缺少指纹时按水印后图片补算。 */
    private static String fingerprintOf(EvaluationMaterial material) {
        if (material.getPerceptualHash() != null) return material.getPerceptualHash();
        return material.getContent() == null ? null : EvaluationImageSimilarity.fingerprint(material.getContent());
    }

    private static boolean isImage(EvaluationMaterial material) {
        return material.getContentType() != null && material.getContentType().startsWith("image/");
    }

    private static FileKind detectKind(byte[] data) {
        if (startsWith(data, "%PDF-".getBytes(StandardCharsets.US_ASCII)))
            return new FileKind(".pdf", "application/pdf");
        if (data.length >= 8 && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G')
            return new FileKind(".png", "image/png");
        if (data.length >= 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF)
            return new FileKind(".jpg", "image/jpeg");
        throw BizException.badRequest("材料仅支持 PNG、JPEG 和 PDF");
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if (data[i] != prefix[i]) return false;
        return true;
    }

    private static String filenameOf(String original, FileKind kind) {
        String base = original == null || original.isBlank() ? "material" : original.trim();
        int slash = Math.max(base.lastIndexOf('/'), base.lastIndexOf('\\'));
        if (slash >= 0) base = base.substring(slash + 1);
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        base = base.replaceAll("[\\p{Cntrl}\"<>|:*?]", "_").trim();
        if (base.isEmpty()) base = "material";
        if (base.length() > 100) base = base.substring(0, 100);
        return base + kind.extension();
    }

    private static String text(String value, int max, String name) {
        if (value == null || value.isBlank()) throw BizException.badRequest(name + "不能为空");
        String trimmed = value.strip();
        if (trimmed.length() > max) throw BizException.badRequest(name + "超出长度限制");
        return trimmed;
    }

    private static String percent(double similarity) {
        return "%.1f%%".formatted(similarity * 100);
    }
}
