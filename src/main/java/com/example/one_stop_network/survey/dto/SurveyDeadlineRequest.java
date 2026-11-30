package com.example.one_stop_network.survey.dto;

/**
 * 管理员延长问卷截止时间。
 *
 * @param deadline 新的截止时间（ISO-8601，如 2026-12-01T10:00:00Z），必须晚于当前时间与原截止时间
 * @param reason   操作原因（可选，写入审计日志）
 */
public record SurveyDeadlineRequest(String deadline, String reason) {
}
