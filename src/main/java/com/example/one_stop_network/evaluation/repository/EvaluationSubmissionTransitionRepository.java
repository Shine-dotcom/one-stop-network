package com.example.one_stop_network.evaluation.repository;

import com.example.one_stop_network.evaluation.domain.EvaluationSubmissionTransition;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EvaluationSubmissionTransitionRepository extends JpaRepository<EvaluationSubmissionTransition, Long> {
    List<EvaluationSubmissionTransition> findBySubmissionIdOrderByCreatedAtAscIdAsc(Long submissionId);

    List<EvaluationSubmissionTransition> findByPeriodIdOrderByCreatedAtAscIdAsc(Long periodId);
}
