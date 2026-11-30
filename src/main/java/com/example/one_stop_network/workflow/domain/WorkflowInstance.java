package com.example.one_stop_network.workflow.domain;

import com.example.one_stop_network.workflow.enums.WorkflowStatus;
import com.example.one_stop_network.workflow.enums.WorkflowStep;
import jakarta.persistence.*;
import java.time.Instant;

/** 工作流实例（骨架，不填具体内容）。 */
@Entity
@Table(name = "workflow_instance")
public class WorkflowInstance {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 当前所处步骤。 */
    @Enumerated(EnumType.STRING)
    @Column(length = 64)
    private WorkflowStep currentStep;

    /** 实例状态。 */
    @Enumerated(EnumType.STRING)
    @Column(length = 32)
    private WorkflowStatus status;

    /** 发起人。 */
    private Long initiatorUserId;

    private Instant createdAt;
    private Instant updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public WorkflowStep getCurrentStep() { return currentStep; }
    public void setCurrentStep(WorkflowStep currentStep) { this.currentStep = currentStep; }
    public WorkflowStatus getStatus() { return status; }
    public void setStatus(WorkflowStatus status) { this.status = status; }
    public Long getInitiatorUserId() { return initiatorUserId; }
    public void setInitiatorUserId(Long initiatorUserId) { this.initiatorUserId = initiatorUserId; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
