package com.example.one_stop_network.evaluation.repository;

import com.example.one_stop_network.evaluation.domain.EvaluationNotification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EvaluationNotificationRepository extends JpaRepository<EvaluationNotification, Long> {
    List<EvaluationNotification> findByUserIdOrderByCreatedAtDesc(Long userId);
    List<EvaluationNotification> findByUserIdAndReadAtIsNullOrderByCreatedAtDesc(Long userId);
    long countByUserIdAndReadAtIsNull(Long userId);
    Optional<EvaluationNotification> findByIdAndUserId(Long id, Long userId);
    boolean existsByPeriodIdAndUserIdAndKind(Long periodId, Long userId, String kind);
    Optional<EvaluationNotification> findByPeriodIdAndUserIdAndKind(Long periodId, Long userId, String kind);
}
