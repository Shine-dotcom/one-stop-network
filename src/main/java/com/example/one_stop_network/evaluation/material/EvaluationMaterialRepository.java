package com.example.one_stop_network.evaluation.material;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface EvaluationMaterialRepository extends JpaRepository<EvaluationMaterial, Long> {
    List<EvaluationMaterial> findBySubmissionIdOrderByIdAsc(Long submissionId);
    void deleteBySubmissionId(Long submissionId);
}
