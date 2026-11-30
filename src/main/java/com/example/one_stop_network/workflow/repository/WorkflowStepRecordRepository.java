package com.example.one_stop_network.workflow.repository;

import com.example.one_stop_network.workflow.domain.WorkflowStepRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface WorkflowStepRecordRepository extends JpaRepository<WorkflowStepRecord, Long> {
    List<WorkflowStepRecord> findByInstanceIdOrderByStartedAtAsc(Long instanceId);
}
