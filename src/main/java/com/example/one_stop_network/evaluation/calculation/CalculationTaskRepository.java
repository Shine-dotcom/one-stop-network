package com.example.one_stop_network.evaluation.calculation;

import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.List;

public interface CalculationTaskRepository extends JpaRepository<CalculationTask,Long> {
    List<CalculationTask> findByStatusAndDispatchedFalseAndScheduledAtLessThanEqualOrderByScheduledAtAscIdAsc(CalculationTask.Status status, Instant time);
    List<CalculationTask> findByStatusAndUpdatedAtLessThanOrderByUpdatedAtAscIdAsc(CalculationTask.Status status, Instant time);
    List<CalculationTask> findByScopeKeyAndStatusOrderByCreatedAtDescIdAsc(String scopeKey, CalculationTask.Status status);
    List<CalculationTask> findByAcademicYearAndClassCodeOrderByCreatedAtDescIdDesc(String academicYear, String classCode);
    List<CalculationTask> findTop100ByAcademicYearOrderByCreatedAtDescIdDesc(String academicYear);
    List<CalculationTask> findTop100ByOrderByCreatedAtDescIdDesc();
}
