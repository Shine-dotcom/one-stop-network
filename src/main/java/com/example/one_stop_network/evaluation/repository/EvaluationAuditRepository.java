package com.example.one_stop_network.evaluation.repository;
import com.example.one_stop_network.evaluation.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
import java.time.Instant;
public interface EvaluationAuditRepository extends JpaRepository<EvaluationAudit, Long> {
    List<EvaluationAudit> findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(Instant start, Instant end); List<EvaluationAudit> findBySubmissionIdOrderByCreatedAtAsc(Long submissionId);
    List<EvaluationAudit> findByPeriodIdOrderByCreatedAtAsc(Long periodId);
}
