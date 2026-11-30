package com.example.one_stop_network.evaluation.material;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/**
 * 综测材料：只保存水印后的副本。
 * 上传时先落 PROCESSING 元信息，原始无水印字节仅在异步任务内存中短暂存在；
 * 处理失败不写库，学生重新上传即可。
 *
 * <p>同时在原图上传时计算感知指纹（{@link EvaluationImageSimilarity}），
 * 用于同一申报内近似图片覆盖和跨申报重复图片提示。</p>
 */
@Entity
@Table(name = "evaluation_material", indexes = @Index(name = "idx_eval_material_submission", columnList = "submissionId"))
public class EvaluationMaterial {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long submissionId;
    @Column(nullable = false) private String filename;
    @Column(nullable = false) private String contentType;
    /** 水印后的二进制；PROCESSING/FAILED 时为空。 */
    @Column(columnDefinition = "bytea") private byte[] content;
    @Column(nullable = false) private Instant createdAt;
    @Enumerated(EnumType.STRING) @Column(length = 16) private MaterialStatus status;
    @Column(length = 300) private String failureReason;
    private Integer size;
    private Instant watermarkedAt;
    /** 异步任务令牌：同一材料被连续覆盖时，旧任务不得写回。 */
    @Column(length = 36) private String uploadToken;

    /** 原始上传图片的感知指纹；PDF 或历史数据为 null。 */
    @Column(length = 32) private String perceptualHash;
    /** 跨申报发现近似图片时，记录对方申报与材料，供审核人比对；不删除双方原始材料。 */
    private Long duplicateSubmissionId;
    private Long duplicateMaterialId;
    private Double duplicateSimilarity;

    /** 软删除：材料文件与字节保留，仅从正常查询与预览中隐藏。 */
    @Column(columnDefinition = "boolean default false")
    private Boolean deleted = false;
    private Instant deletedAt;
    private Long deletedBy;
    @Column(length = 1000)
    private String deleteReason;

    @PostLoad
    void restoreLegacyStatus() {
        if (status == null) {
            status = content == null || content.length == 0 ? MaterialStatus.FAILED : MaterialStatus.READY;
            if (size == null && content != null) size = content.length;
        }
    }

    protected EvaluationMaterial() {}

    public EvaluationMaterial(Long submissionId, String filename, String contentType, String perceptualHash) {
        this.submissionId = submissionId;
        this.filename = filename;
        this.contentType = contentType;
        this.perceptualHash = perceptualHash;
        this.createdAt = Instant.now();
        this.status = MaterialStatus.PROCESSING;
        this.content = new byte[0];
        this.size = 0;
        this.uploadToken = UUID.randomUUID().toString();
    }

    /** 同一申报内重复上传近似图片：原地复用材料行，等待新水印任务覆盖。 */
    public void beginReplace(String filename, String contentType, String perceptualHash) {
        this.filename = filename;
        this.contentType = contentType;
        this.perceptualHash = perceptualHash;
        this.content = new byte[0];
        this.size = 0;
        this.failureReason = null;
        this.status = MaterialStatus.PROCESSING;
        this.createdAt = Instant.now();
        this.watermarkedAt = null;
        this.uploadToken = UUID.randomUUID().toString();
    }

    public void markReady(WatermarkClient.Result result) {
        this.content = result.bytes();
        this.contentType = result.contentType();
        this.size = result.bytes().length;
        this.status = MaterialStatus.READY;
        this.failureReason = null;
        this.watermarkedAt = Instant.now();
    }

    public void markFailed(String reason) {
        this.status = MaterialStatus.FAILED;
        this.failureReason = reason == null || reason.isBlank() ? "水印生成失败，请重新上传" : reason;
        this.content = new byte[0];
        this.size = 0;
    }

    public void setDuplicateEvidence(Long submissionId, Long materialId, Double similarity) {
        this.duplicateSubmissionId = submissionId;
        this.duplicateMaterialId = materialId;
        this.duplicateSimilarity = similarity;
    }

    /** 删除默认软删除：保留水印文件与元数据，满足审计追溯与留存要求。 */
    public void softDelete(String reason, Long actorId, Instant at) {
        this.deleted = true;
        this.deleteReason = reason;
        this.deletedBy = actorId;
        this.deletedAt = at;
    }

    public boolean isDeleted() { return Boolean.TRUE.equals(deleted); }
    public Instant getDeletedAt() { return deletedAt; }
    public Long getDeletedBy() { return deletedBy; }
    public String getDeleteReason() { return deleteReason; }

    public Long getId() { return id; }
    public Long getSubmissionId() { return submissionId; }
    public String getFilename() { return filename; }
    public String getContentType() { return contentType; }
    public byte[] getContent() { return content; }
    public Instant getCreatedAt() { return createdAt; }
    public MaterialStatus getStatus() { return status; }
    public String getFailureReason() { return failureReason; }
    public Integer getSize() { return size; }
    public Instant getWatermarkedAt() { return watermarkedAt; }
    public String getUploadToken() { return uploadToken; }
    public String getPerceptualHash() { return perceptualHash; }
    public Long getDuplicateSubmissionId() { return duplicateSubmissionId; }
    public Long getDuplicateMaterialId() { return duplicateMaterialId; }
    public Double getDuplicateSimilarity() { return duplicateSimilarity; }
}
