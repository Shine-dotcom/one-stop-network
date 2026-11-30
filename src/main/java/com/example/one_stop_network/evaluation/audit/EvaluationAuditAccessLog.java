package com.example.one_stop_network.evaluation.audit;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;

import java.time.Instant;

/**
 * 审计日志访问留痕：每次检索、查看明细、导出或读取学年归档统计都单独写一条。
 * 与审计日志分表存储，形成“业务操作审计 + 日志访问审计”的双重留痕。
 */
@Entity
@Immutable
@Table(name = "evaluation_audit_access_log", indexes = {
        @Index(name = "idx_eval_audit_access_time", columnList = "occurred_at"),
        @Index(name = "idx_eval_audit_access_actor", columnList = "actor_account")
})
public class EvaluationAuditAccessLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** {@link AuditOperation} 枚举名，如 AUDIT_LOG_QUERY。 */
    @Column(name = "access_type", nullable = false, length = 64)
    private String accessType;

    private Long actorUserId;

    @Column(name = "actor_account", length = 64)
    private String actorAccount;

    @Column(length = 64)
    private String actorName;

    @Column(length = 255)
    private String actorRole;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(length = 64)
    private String ipAddress;

    @Column(length = 512)
    private String terminal;

    /** 本次访问使用的筛选条件摘要。 */
    @Column(length = 1000)
    private String filters;

    private Integer resultCount;

    @Column(length = 1000)
    private String detail;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getAccessType() { return accessType; }
    public void setAccessType(String accessType) { this.accessType = accessType; }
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
    public String getFilters() { return filters; }
    public void setFilters(String filters) { this.filters = filters; }
    public Integer getResultCount() { return resultCount; }
    public void setResultCount(Integer resultCount) { this.resultCount = resultCount; }
    public String getDetail() { return detail; }
    public void setDetail(String detail) { this.detail = detail; }
}
