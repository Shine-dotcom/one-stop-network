package com.example.one_stop_network.workflow.dto;

import com.example.one_stop_network.workflow.domain.WorkflowInstance;
import com.example.one_stop_network.workflow.enums.WorkflowStatus;
import com.example.one_stop_network.workflow.enums.WorkflowStep;

import java.time.Instant;

/** 工作流实例视图（骨架）。 */
public record WorkflowInstanceView(
        Long id,
        WorkflowStep currentStep,
        WorkflowStatus status,
        Long initiatorUserId,
        Instant createdAt,
        Instant updatedAt
) {
    public static WorkflowInstanceView from(WorkflowInstance instance) {
        return new WorkflowInstanceView(
                instance.getId(),
                instance.getCurrentStep(),
                instance.getStatus(),
                instance.getInitiatorUserId(),
                instance.getCreatedAt(),
                instance.getUpdatedAt()
        );
    }
}
