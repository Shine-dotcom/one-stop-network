package com.example.one_stop_network.evaluation.audit;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;

import java.time.Instant;

/**
 * 结构化的综测审计日志，独立于业务表存储。
 *
 * <p>只追加、不更新、不删除：实体标记为 {@link Immutable}，服务层只提供 save，
 * 没有任何 update/delete 入口；生产库可配合 scripts/evaluation-audit-log-hardening.sql
 * 中的数据库触发器再次兜底。</p>
 */
@Entity
@Immutable
@Table(name = "evaluation_audit_log", indexes = {
        @Index(name = "idx_eval_audit_log_time", columnList = "occurred_at"),
        @Index(name = "idx_eval_audit_log_actor", columnList = "actor_account"),
        @Index(name = "idx_eval_audit_log_object", columnList = "object_type,object_id"),
        @Index(name = "idx_eval_audit_log_year", columnList = "academic_year"),
        @Index(name = "idx_eval_audit_log_period", columnList = "period_id")
})
public class EvaluationAuditLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** {@link AuditOperation} 枚举名，如 REVIEW_APPROVED。 */
    @Column(name = "operation_type", nullable = false, length = 64)
    private String operationType;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 32)
    private AuditCategory category;

    @Enumerated(EnumType.STRING)
    @Column(name = "object_type", nullable = false, length = 32)
    private AuditObjectType objectType;

    @Column(name = "object_id")
    private Long objectId;

    private Long submissionId;
    private Long studentId;
    private Long periodId;

    /** 按学年归档的检索键，如 2026-2027。 */
    @Column(name = "academic_year", length = 32)
    private String academicYear;

    private Long actorUserId;

    @Column(name = "actor_account", length = 64)
    private String actorAccount;

    @Column(length = 64)
    private String actorName;

    /** 操作时角色快照，多角色以逗号分隔。 */
    @Column(length = 255)
    private String actorRole;

    /** 精确到秒的操作时间。 */
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(length = 64)
    private String ipAddress;

    @Column(length = 512)
    private String terminal;

    @Column(columnDefinition = "text")
    private String beforeSnapshot;

    @Column(columnDefinition = "text")
    private String afterSnapshot;

    /** 字段级变更：{"字段":{"before":"…","after":"…"}}。 */
    @Column(columnDefinition = "text")
    private String changes;

    @Column(length = 1000)
    private String reason;

    @Column(length = 2000)
    private String remark;

    /** 按学校档案要求计算的最早可清理时间；为空表示不适用。 */
    private Instant retainUntil;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getOperationType() { return operationType; }
    public void setOperationType(String operationType) { this.operationType = operationType; }
    public AuditCategory getCategory() { return category; }
    public void setCategory(AuditCategory category) { this.category = category; }
    public AuditObjectType getObjectType() { return objectType; }
    public void setObjectType(AuditObjectType objectType) { this.objectType = objectType; }
    public Long getObjectId() { return objectId; }
    public void setObjectId(Long objectId) { this.objectId = objectId; }
    public Long getSubmissionId() { return submissionId; }
    public void setSubmissionId(Long submissionId) { this.submissionId = submissionId; }
    public Long getStudentId() { return studentId; }
    public void setStudentId(Long studentId) { this.studentId = studentId; }
    public Long getPeriodId() { return periodId; }
    public void setPeriodId(Long periodId) { this.periodId = periodId; }
    public String getAcademicYear() { return academicYear; }
    public void setAcademicYear(String academicYear) { this.academicYear = academicYear; }
    public Long getActorUserId() { return actorUserId; }
    public void setActorUserId(Long actorUserId) { this.actorUserId = actorUserId; }
    public String getActorAccount() { return actorAccount; }
    public void setActorAccount(String actorAccount) { this.actorAccount = actorAccount; }
    public String getActorName() { return actorName; }
    public void setActorName(String actorName) { this.actorName = actorName; }
    public String getActorRole() { return actorRole; }
    public void setActorRole(String actorRole) { this.actorRole = actorRole; }
    public Instant getOccurredAt() { return occurredAt; }
    public void setOccurredAt(Instant occurredAt) { this.occurredAt = occurredAt; }
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    public String getTerminal() { return terminal; }
    public void setTerminal(String terminal) { this.terminal = terminal; }
    public String getBeforeSnapshot() { return beforeSnapshot; }
    public void setBeforeSnapshot(String beforeSnapshot) { this.beforeSnapshot = beforeSnapshot; }
    public String getAfterSnapshot() { return afterSnapshot; }
    public void setAfterSnapshot(String afterSnapshot) { this.afterSnapshot = afterSnapshot; }
    public String getChanges() { return changes; }
    public void setChanges(String changes) { this.changes = changes; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public Instant getRetainUntil() { return retainUntil; }
    public void setRetainUntil(Instant retainUntil) { this.retainUntil = retainUntil; }
}
