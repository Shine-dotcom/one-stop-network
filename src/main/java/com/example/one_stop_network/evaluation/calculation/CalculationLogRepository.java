package com.example.one_stop_network.evaluation.calculation;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface CalculationLogRepository extends JpaRepository<CalculationLog,Long> {
 java.util.Optional<CalculationLog> findTopByScopeKeyAndKindInOrderByCreatedAtDescIdDesc(String scopeKey,java.util.Collection<String> kinds);
 List<CalculationLog> findTop100ByAdministratorNotificationTrueAndAcknowledgedFalseOrderByCreatedAtDesc();
}
