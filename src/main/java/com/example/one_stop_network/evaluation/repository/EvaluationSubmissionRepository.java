package com.example.one_stop_network.evaluation.repository;
import com.example.one_stop_network.evaluation.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
import java.time.Instant;
public interface EvaluationSubmissionRepository extends JpaRepository<EvaluationSubmission, Long> {
    List<EvaluationSubmission> findByPeriodId(Long periodId); List<EvaluationSubmission> findByPeriodIdAndStudentId(Long periodId, Long studentId); List<EvaluationSubmission> findByPeriodIdAndStudentIdAndStatus(Long periodId, Long studentId, ReviewStatus status);
}
