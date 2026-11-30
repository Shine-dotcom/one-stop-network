package com.example.one_stop_network.evaluation.material;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface EvaluationMaterialRepository extends JpaRepository<EvaluationMaterial, Long> {
    List<EvaluationMaterial> findBySubmissionIdOrderByIdAsc(Long submissionId);
    void deleteBySubmissionId(Long submissionId);
    long countBySubmissionId(Long submissionId);
    List<EvaluationMaterial> findByStatus(MaterialStatus status);

    /** 把超时或重启遗留的待处理材料标记为失败，避免学生一直看到“生成中”。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update EvaluationMaterial m set m.status = :failed, m.failureReason = :reason, m.size = 0 "
            + "where m.status = :processing and m.createdAt < :cutoff")
    int failStale(@Param("processing") MaterialStatus processing, @Param("failed") MaterialStatus failed,
                  @Param("cutoff") Instant cutoff, @Param("reason") String reason);
}
