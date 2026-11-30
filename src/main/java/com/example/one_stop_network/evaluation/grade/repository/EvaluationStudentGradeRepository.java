package com.example.one_stop_network.evaluation.grade.repository;

import com.example.one_stop_network.evaluation.grade.domain.EvaluationStudentGrade;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EvaluationStudentGradeRepository extends JpaRepository<EvaluationStudentGrade, Long> {
    List<EvaluationStudentGrade> findByImportIdOrderByStudentNumberAsc(Long importId);
    void deleteByImportId(Long importId);
}
