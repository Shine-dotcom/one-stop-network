package com.example.one_stop_network.evaluation.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.math.BigDecimal;

@Entity
@Table(name = "evaluation_submission")
public class EvaluationSubmission {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long studentId;
    private Long periodId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private EvaluationCategory category;
    private String title;
    @Column(length = 4000)
    private String description;
    @Column(precision = 12, scale = 4)
    private BigDecimal approvedScore;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ReviewStatus status;
    @Column(length = 1000)
    private String rejectionReason;
    /** 选中的预设驳回原因编码，逗号分隔，便于统计与筛选。 */
    @Column(length = 255)
    private String rejectionReasonCodes;
    /** 判定为重复申报时，审核人指定保留的申报ID；未指定时为空。 */
    private Long duplicateOfId;
    private Long reviewerId;
    private Instant reviewedAt;
    /** 首次提交时间；旧数据可能为空，展示时回退到 updatedAt。 */
    private Instant createdAt;
    private Instant updatedAt;
    /**
     * 软删除标记。删除申报只置位并保留全部内容、材料与审计历史，不做物理删除。
     * 旧数据没有该列时为 null，统一按“未删除”处理。
     */
    @Column(columnDefinition = "boolean default false")
    private Boolean deleted = false;
    private Instant deletedAt;
    private Long deletedBy;
    @Column(length = 1000)
    private String deleteReason;

    /**
     * 推送审核：任课老师/班主任/辅导员可把材料转给辅导员或校领导处理。
     * 取值 COUNSELOR / SCHOOL_LEADER；为空表示未推送。
     */
    @Column(length = 32)
    private String pushedTo;
    private Long pushedBy;
    @Column(length = 64)
    private String pushedByName;
    private Instant pushedAt;
    @Column(length = 500)
    private String pushReason;

    /** 最近一次审核人姓名，仅用于展示，不落库。 */
    @Transient
    private String reviewerName;
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getStudentId() { return studentId; }
    public void setStudentId(Long studentId) { this.studentId = studentId; }
    public Long getPeriodId() { return periodId; }
    public void setPeriodId(Long periodId) { this.periodId = periodId; }
    public EvaluationCategory getCategory() { return category; }
    public void setCategory(EvaluationCategory category) { this.category = category; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public BigDecimal getApprovedScore() { return approvedScore; }
    public void setApprovedScore(BigDecimal approvedScore) { this.approvedScore = approvedScore; }
    public ReviewStatus getStatus() { return status; }
    public void setStatus(ReviewStatus status) { this.status = status; }
    public String getRejectionReason() { return rejectionReason; }
    public void setRejectionReason(String rejectionReason) { this.rejectionReason = rejectionReason; }
    public String getRejectionReasonCodes() { return rejectionReasonCodes; }
    public void setRejectionReasonCodes(String rejectionReasonCodes) { this.rejectionReasonCodes = rejectionReasonCodes; }
    public Long getDuplicateOfId() { return duplicateOfId; }
    public void setDuplicateOfId(Long duplicateOfId) { this.duplicateOfId = duplicateOfId; }
    public Long getReviewerId() { return reviewerId; }
    public void setReviewerId(Long reviewerId) { this.reviewerId = reviewerId; }
    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public boolean isDeleted() { return Boolean.TRUE.equals(deleted); }
    public void setDeleted(Boolean deleted) { this.deleted = deleted; }
    public Instant getDeletedAt() { return deletedAt; }
    public void setDeletedAt(Instant deletedAt) { this.deletedAt = deletedAt; }
    public Long getDeletedBy() { return deletedBy; }
    public void setDeletedBy(Long deletedBy) { this.deletedBy = deletedBy; }
    public String getDeleteReason() { return deleteReason; }
    public void setDeleteReason(String deleteReason) { this.deleteReason = deleteReason; }
    public String getPushedTo() { return pushedTo; }
    public void setPushedTo(String pushedTo) { this.pushedTo = pushedTo; }
    public Long getPushedBy() { return pushedBy; }
    public void setPushedBy(Long pushedBy) { this.pushedBy = pushedBy; }
    public String getPushedByName() { return pushedByName; }
    public void setPushedByName(String pushedByName) { this.pushedByName = pushedByName; }
    public Instant getPushedAt() { return pushedAt; }
    public void setPushedAt(Instant pushedAt) { this.pushedAt = pushedAt; }
    public String getPushReason() { return pushReason; }
    public void setPushReason(String pushReason) { this.pushReason = pushReason; }
    public String getReviewerName() { return reviewerName; }
    public void setReviewerName(String reviewerName) { this.reviewerName = reviewerName; }
}
