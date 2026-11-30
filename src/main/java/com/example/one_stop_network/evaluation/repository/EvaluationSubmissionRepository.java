package com.example.one_stop_network.evaluation.repository;

import com.example.one_stop_network.evaluation.domain.EvaluationSubmission;
import com.example.one_stop_network.evaluation.domain.ReviewStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface EvaluationSubmissionRepository extends JpaRepository<EvaluationSubmission, Long> {

    /** 正常业务只读未软删除的申报；已删除条目仅保留在审计/追溯场景。 */
    @Query("select s from EvaluationSubmission s where s.periodId = :periodId "
            + "and (s.deleted is null or s.deleted = false) order by s.id")
    List<EvaluationSubmission> findActiveByPeriodId(@Param("periodId") Long periodId);

    @Query("select s from EvaluationSubmission s where s.periodId = :periodId and s.studentId = :studentId "
            + "and (s.deleted is null or s.deleted = false) order by s.id")
    List<EvaluationSubmission> findActiveByPeriodIdAndStudentId(@Param("periodId") Long periodId,
                                                                @Param("studentId") Long studentId);

    @Query("select s from EvaluationSubmission s where s.periodId = :periodId and s.studentId = :studentId "
            + "and s.status = :status and (s.deleted is null or s.deleted = false) order by s.id")
    List<EvaluationSubmission> findActiveByPeriodIdAndStudentIdAndStatus(@Param("periodId") Long periodId,
                                                                        @Param("studentId") Long studentId,
                                                                        @Param("status") ReviewStatus status);

    @Query("select s from EvaluationSubmission s where (s.deleted is null or s.deleted = false) order by s.id")
    List<EvaluationSubmission> findAllActive();

    @Query("select count(s) from EvaluationSubmission s where s.studentId = :studentId "
            + "and (s.deleted is null or s.deleted = false)")
    long countActiveByStudentId(@Param("studentId") Long studentId);

    /* ---------------- 兼容旧调用：统一只返回未删除数据 ---------------- */

    default List<EvaluationSubmission> findByPeriodId(Long periodId) {
        return findActiveByPeriodId(periodId);
    }

    default List<EvaluationSubmission> findByPeriodIdAndStudentId(Long periodId, Long studentId) {
        return findActiveByPeriodIdAndStudentId(periodId, studentId);
    }

    default List<EvaluationSubmission> findByPeriodIdAndStudentIdAndStatus(Long periodId, Long studentId,
                                                                          ReviewStatus status) {
        return findActiveByPeriodIdAndStudentIdAndStatus(periodId, studentId, status);
    }

    default List<EvaluationSubmission> findAllForEvaluation() {
        return findAllActive();
    }
}
