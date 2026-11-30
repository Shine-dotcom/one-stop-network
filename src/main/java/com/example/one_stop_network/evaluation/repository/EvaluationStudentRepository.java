package com.example.one_stop_network.evaluation.repository;
import com.example.one_stop_network.evaluation.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
import java.time.Instant;
public interface EvaluationStudentRepository extends JpaRepository<EvaluationStudent, Long> {
    Optional<EvaluationStudent> findByUserId(Long userId); List<EvaluationStudent> findByClassNameAndGraduatedFrozenFalse(String className); List<EvaluationStudent> findByClassName(String className);
    Optional<EvaluationStudent> findByStudentNumber(String studentNumber);
}
