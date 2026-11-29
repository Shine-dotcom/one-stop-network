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
}
