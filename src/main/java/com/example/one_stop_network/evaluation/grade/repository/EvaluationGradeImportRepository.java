package com.example.one_stop_network.evaluation.grade.repository;

import com.example.one_stop_network.evaluation.grade.domain.EvaluationGradeImport;
import com.example.one_stop_network.evaluation.grade.domain.GradeImportStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EvaluationGradeImportRepository extends JpaRepository<EvaluationGradeImport, Long> {
    List<EvaluationGradeImport> findTop100ByOrderByCreatedAtDescIdDesc();
    List<EvaluationGradeImport> findByAcademicYearAndClassNameOrderByCreatedAtDescIdDesc(String academicYear, String className);
    Optional<EvaluationGradeImport> findFirstByAcademicYearAndClassNameAndTermAndStatusOrderByCreatedAtDescIdDesc(
            String academicYear, String className, String term, GradeImportStatus status);
}
