package com.example.one_stop_network.survey.dto;

/**
 * 管理员提前关闭问卷。
 *
 * @param reason 关闭原因（可选，写入审计日志；未填写时记为「管理员提前关闭」）
 */
public record SurveyCloseRequest(String reason) {
}
