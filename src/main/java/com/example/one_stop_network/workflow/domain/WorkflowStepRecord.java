package com.example.one_stop_network.workflow.domain;

import com.example.one_stop_network.workflow.enums.WorkflowStatus;
import com.example.one_stop_network.workflow.enums.WorkflowStep;
import jakarta.persistence.*;
import java.time.Instant;

/** 单个步骤的执行记录（骨架，不填具体内容）。 */
@Entity
@Table(name = "workflow_step_record")
public class WorkflowStepRecord {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 所属工作流实例。 */
    private Long instanceId;

    @Enumerated(EnumType.STRING)
    @Column(length = 64)
    private WorkflowStep step;

    @Enumerated(EnumType.STRING)
    @Column(length = 32)
    private WorkflowStatus status;

    /** 执行人（人工步骤为辅导员）。 */
    private Long operatorUserId;

    /** 步骤结果 / 备注摘要。 */
    @Column(length = 4000)
    private String resultSummary;

    private Instant startedAt;
    private Instant finishedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getInstanceId() { return instanceId; }
    public void setInstanceId(Long instanceId) { this.instanceId = instanceId; }
    public WorkflowStep getStep() { return step; }
    public void setStep(WorkflowStep step) { this.step = step; }
    public WorkflowStatus getStatus() { return status; }
    public void setStatus(WorkflowStatus status) { this.status = status; }
    public Long getOperatorUserId() { return operatorUserId; }
    public void setOperatorUserId(Long operatorUserId) { this.operatorUserId = operatorUserId; }
    public String getResultSummary() { return resultSummary; }
    public void setResultSummary(String resultSummary) { this.resultSummary = resultSummary; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant finishedAt) { this.finishedAt = finishedAt; }
}
