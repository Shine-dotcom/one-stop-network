package com.example.one_stop_network.workflow.repository;

import com.example.one_stop_network.workflow.domain.WorkflowInstance;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkflowInstanceRepository extends JpaRepository<WorkflowInstance, Long> {
}
