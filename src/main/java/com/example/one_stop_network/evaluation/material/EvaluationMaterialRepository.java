package com.example.one_stop_network.evaluation.material;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface EvaluationMaterialRepository extends JpaRepository<EvaluationMaterial, Long> {
    @Query("select m from EvaluationMaterial m where m.submissionId = :submissionId "
            + "and (m.deleted is null or m.deleted = false) order by m.id")
    List<EvaluationMaterial> findActiveBySubmissionId(@Param("submissionId") Long submissionId);

    @Query("select count(m) from EvaluationMaterial m where m.submissionId = :submissionId "
            + "and (m.deleted is null or m.deleted = false)")
    long countActiveBySubmissionId(@Param("submissionId") Long submissionId);

    List<EvaluationMaterial> findByStatus(MaterialStatus status);

    /* ---------------- 兼容旧调用：统一只返回未删除数据 ---------------- */

    default List<EvaluationMaterial> findBySubmissionIdOrderByIdAsc(Long submissionId) {
        return findActiveBySubmissionId(submissionId);
    }

    default long countBySubmissionId(Long submissionId) {
        return countActiveBySubmissionId(submissionId);
    }

    /** 兼容旧物理删除入口：改为软删除，保留水印文件与审计材料。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update EvaluationMaterial m set m.deleted = true, m.deletedAt = CURRENT_TIMESTAMP, "
            + "m.deleteReason = '随申报删除' where m.submissionId = :submissionId "
            + "and (m.deleted is null or m.deleted = false)")
    int softDeleteBySubmissionId(@Param("submissionId") Long submissionId);

    default void deleteBySubmissionId(Long submissionId) {
        softDeleteBySubmissionId(submissionId);
    }

    /** 把超时或重启遗留的待处理材料标记为失败，避免学生一直看到“生成中”。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update EvaluationMaterial m set m.status = :failed, m.failureReason = :reason, m.size = 0 "
            + "where m.status = :processing and m.createdAt < :cutoff")
    int failStale(@Param("processing") MaterialStatus processing, @Param("failed") MaterialStatus failed,
                  @Param("cutoff") Instant cutoff, @Param("reason") String reason);
}
