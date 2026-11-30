package com.example.one_stop_network.evaluation.export;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface EvaluationExportLogRepository extends JpaRepository<EvaluationExportLog, Long> {
    List<EvaluationExportLog> findTop500ByOrderByCreatedAtDescIdDesc();

    List<EvaluationExportLog> findTop500ByCreatedAtBetweenOrderByCreatedAtDescIdDesc(Instant from, Instant to);
}
