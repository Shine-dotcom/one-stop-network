package com.example.one_stop_network.evaluation.calculation;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface ScoreSnapshotRepository extends JpaRepository<ScoreSnapshot,Long> {
 List<ScoreSnapshot> findByGenerationOrderByClassRankAscStudentIdAsc(String generation);
}
