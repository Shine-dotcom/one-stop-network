package com.example.one_stop_network.evaluation.repository;
import com.example.one_stop_network.evaluation.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
import java.time.Instant;
public interface EvaluationPeriodRepository extends JpaRepository<EvaluationPeriod, Long> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select p from EvaluationPeriod p where p.id = :id")
    Optional<EvaluationPeriod> lockById(@org.springframework.data.repository.query.Param("id") Long id);
    List<EvaluationPeriod> findByEnabledTrueAndArchivedFalseAndCloseAtLessThanEqual(Instant now);
    List<EvaluationPeriod> findByStatusAndArchivedFalse(PeriodStatus status);
    List<EvaluationPeriod> findByStatusAndArchivedFalseAndOpenAtLessThanEqual(PeriodStatus status, Instant now);
    List<EvaluationPeriod> findByStatusAndArchivedFalseAndCloseAtLessThanEqual(PeriodStatus status, Instant now);
    List<EvaluationPeriod> findByArchivedFalseAndReminderHoursIsNotNullAndReminderSentAtIsNull();
    boolean existsByAcademicYearAndClassNameAndArchivedFalse(String academicYear, String className);
    long countByAcademicYearAndClassName(String academicYear, String className);
    List<EvaluationPeriod> findByAcademicYearOrderByClassNameAsc(String academicYear);
    List<EvaluationPeriod> findByAcademicYearAndClassNameOrderByIdAsc(String academicYear, String className);
}
