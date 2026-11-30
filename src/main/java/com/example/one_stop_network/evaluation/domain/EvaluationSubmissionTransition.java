package com.example.one_stop_network.evaluation.domain;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * 申报状态流转日志。
 *
 * 每条记录对应一次状态变更：变更前状态、变更后状态、操作人、操作时间、
 * 操作说明/驳回理由、备注。日志只追加，不提供修改或删除入口；申报物理删除后
 * 日志仍保留（不建外键），作为公示期复议、事后核查与审计追溯依据。
 */
@Entity
@Table(name = "evaluation_submission_transition", indexes = {
        @Index(name = "idx_eval_transition_submission", columnList = "submission_id"),
        @Index(name = "idx_eval_transition_period", columnList = "period_id")
})
public class EvaluationSubmissionTransition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "submission_id", nullable = false)
    private Long submissionId;

    @Column(name = "student_id")
    private Long studentId;

    @Column(name = "period_id")
    private Long periodId;

    /** 变更前状态；首次提交时为空。 */
    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 32)
    private ReviewStatus fromStatus;

    /** 变更后状态；学生撤回、物理删除时为空。 */
    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", length = 32)
    private ReviewStatus toStatus;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private SubmissionTransitionAction action;

    @Column(name = "actor_user_id")
    private Long actorUserId;

    @Column(name = "actor_account", length = 64)
    private String actorAccount;

    @Column(name = "actor_name", length = 64)
    private String actorName;

    /** 操作人角色快照，如 ROLE_TEACHER、ROLE_STUDENT。 */
    @Column(name = "actor_role", length = 128)
    private String actorRole;

    /** 选中的预设原因编码，逗号分隔，如 MATERIAL_UNCLEAR,OTHER。 */
    @Column(name = "reason_codes", length = 255)
    private String reasonCodes;

    /** 操作说明或驳回理由（含预设原因与文字补充），学生可见。 */
    @Column(length = 2000)
    private String reason;

    /** 审核人备注 / 系统说明。 */
    @Column(length = 1000)
    private String remark;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getSubmissionId() { return submissionId; }
    public void setSubmissionId(Long submissionId) { this.submissionId = submissionId; }
    public Long getStudentId() { return studentId; }
    public void setStudentId(Long studentId) { this.studentId = studentId; }
    public Long getPeriodId() { return periodId; }
    public void setPeriodId(Long periodId) { this.periodId = periodId; }
    public ReviewStatus getFromStatus() { return fromStatus; }
    public void setFromStatus(ReviewStatus fromStatus) { this.fromStatus = fromStatus; }
    public ReviewStatus getToStatus() { return toStatus; }
    public void setToStatus(ReviewStatus toStatus) { this.toStatus = toStatus; }
    public SubmissionTransitionAction getAction() { return action; }
    public void setAction(SubmissionTransitionAction action) { this.action = action; }
    public Long getActorUserId() { return actorUserId; }
    public void setActorUserId(Long actorUserId) { this.actorUserId = actorUserId; }
    public String getActorAccount() { return actorAccount; }
    public void setActorAccount(String actorAccount) { this.actorAccount = actorAccount; }
    public String getActorName() { return actorName; }
    public void setActorName(String actorName) { this.actorName = actorName; }
    public String getActorRole() { return actorRole; }
    public void setActorRole(String actorRole) { this.actorRole = actorRole; }
    public String getReasonCodes() { return reasonCodes; }
    public void setReasonCodes(String reasonCodes) { this.reasonCodes = reasonCodes; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
