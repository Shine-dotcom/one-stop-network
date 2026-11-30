package com.example.one_stop_network.evaluation.api;

import com.example.one_stop_network.evaluation.domain.EvaluationSubmissionTransition;

import java.time.Instant;

/**
 * 申报流转日志视图：变更前后状态、操作人、时间、理由与备注。
 */
public record SubmissionTransitionView(
        Long id,
        Long submissionId,
        Long studentId,
        Long periodId,
        String fromStatus,
        String fromStatusLabel,
        String toStatus,
        String toStatusLabel,
        String action,
        String actionLabel,
        Long actorUserId,
        String actorAccount,
        String actorName,
        String actorRole,
        String reasonCodes,
        String reason,
        String remark,
        Instant createdAt
) {
    public static SubmissionTransitionView from(EvaluationSubmissionTransition row) {
        return new SubmissionTransitionView(
                row.getId(),
                row.getSubmissionId(),
                row.getStudentId(),
                row.getPeriodId(),
                row.getFromStatus() == null ? null : row.getFromStatus().name(),
                row.getFromStatus() == null ? null : row.getFromStatus().getLabel(),
                row.getToStatus() == null ? null : row.getToStatus().name(),
                row.getToStatus() == null ? null : row.getToStatus().getLabel(),
                row.getAction().name(),
                row.getAction().getLabel(),
                row.getActorUserId(),
                row.getActorAccount(),
                row.getActorName(),
                row.getActorRole(),
                row.getReasonCodes(),
                row.getReason(),
                row.getRemark(),
                row.getCreatedAt()
        );
    }
}
