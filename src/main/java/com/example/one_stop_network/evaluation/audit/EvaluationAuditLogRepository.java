package com.example.one_stop_network.evaluation.audit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;

public interface EvaluationAuditLogRepository extends JpaRepository<EvaluationAuditLog, Long>,
        JpaSpecificationExecutor<EvaluationAuditLog> {

    /** 学年归档概览：条数、最早/最晚时间，按学年倒序。 */
    @Query("select a.academicYear as academicYear, count(a) as total, min(a.occurredAt) as firstAt, "
            + "max(a.occurredAt) as lastAt from EvaluationAuditLog a "
            + "where a.academicYear is not null and a.academicYear <> '' "
            + "group by a.academicYear order by a.academicYear desc")
    List<AcademicYearStat> summarizeByAcademicYear();

    List<EvaluationAuditLog> findBySubmissionIdOrderByOccurredAtAscIdAsc(Long submissionId);

    interface AcademicYearStat {
        String getAcademicYear();
        long getTotal();
        Instant getFirstAt();
        Instant getLastAt();
    }
}
