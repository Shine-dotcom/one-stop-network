package com.example.one_stop_network.evaluation.submission;

/**
 * 申报被删除（软删除）后发布，供材料等关联数据同步做软删除并保留物理数据。
 */
public record SubmissionDeletingEvent(Long submissionId, String reason, Long actorId) {
    public SubmissionDeletingEvent(Long submissionId) {
        this(submissionId, "随申报删除", null);
    }
}
