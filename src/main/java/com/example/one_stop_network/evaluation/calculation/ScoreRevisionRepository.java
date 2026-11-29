package com.example.one_stop_network.evaluation.calculation;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ScoreRevisionRepository extends JpaRepository<ScoreRevision,Long> {
    List<ScoreRevision> findTop100ByScopeKeyOrderByCreatedAtDescIdDesc(String scopeKey);
}
