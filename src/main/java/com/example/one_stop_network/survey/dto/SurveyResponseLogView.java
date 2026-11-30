package com.example.one_stop_network.survey.dto;

import java.time.Instant;

/** 答卷操作日志视图，按时间正序展示撤回与重填的前后关系。 */
public record SurveyResponseLogView(
        Long id,
        Long responseId,
        String studentNo,
        String respondentName,
        String action,
        String actionLabel,
        String actorName,
        String actorAccount,
        String actorRole,
        String reason,
        Integer answerCount,
        Instant createdAt) {
}
