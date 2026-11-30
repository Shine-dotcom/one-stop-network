package com.example.one_stop_network.survey.enums;

/**
 * 问卷状态。
 * - DRAFT：草稿，仅创建者可见可编辑；
 * - PUBLISHED：已发布，接收答卷；
 * - CLOSED：已关闭（到达截止时间自动关闭 / 手动关闭），不再接收答卷。
 */
public enum SurveyStatus {
    DRAFT,
    PUBLISHED,
    CLOSED
}
