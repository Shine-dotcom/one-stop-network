package com.example.one_stop_network.evaluation.export;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;

public interface EvaluationExportFileRepository extends JpaRepository<EvaluationExportFile, Long> {
    Optional<EvaluationExportFile> findByFileId(String fileId);

    long deleteByExpiresAtBefore(Instant cutoff);
}
