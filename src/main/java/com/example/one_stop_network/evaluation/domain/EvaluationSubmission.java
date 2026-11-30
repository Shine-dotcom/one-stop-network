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
    /** 判定为重复申报时，审核人指定保留的申报ID；未指定时为空。 */
    private Long duplicateOfId;
    private Long reviewerId;
    private Instant reviewedAt;
    private Instant updatedAt;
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
    public Long getDuplicateOfId() { return duplicateOfId; }
    public void setDuplicateOfId(Long duplicateOfId) { this.duplicateOfId = duplicateOfId; }
    public Long getReviewerId() { return reviewerId; }
    public void setReviewerId(Long reviewerId) { this.reviewerId = reviewerId; }
    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
