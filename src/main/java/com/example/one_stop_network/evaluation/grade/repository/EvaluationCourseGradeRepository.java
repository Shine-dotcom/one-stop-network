package com.example.one_stop_network.evaluation.grade.repository;

import com.example.one_stop_network.evaluation.grade.domain.EvaluationCourseGrade;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EvaluationCourseGradeRepository extends JpaRepository<EvaluationCourseGrade, Long> {
    List<EvaluationCourseGrade> findByImportIdOrderByRowNumberAsc(Long importId);
    void deleteByImportId(Long importId);
}
