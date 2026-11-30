package com.example.one_stop_network.evaluation.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EvaluationAuditAccessLogRepository extends JpaRepository<EvaluationAuditAccessLog, Long> {
    Page<EvaluationAuditAccessLog> findAllByOrderByOccurredAtDescIdDesc(Pageable pageable);
}
