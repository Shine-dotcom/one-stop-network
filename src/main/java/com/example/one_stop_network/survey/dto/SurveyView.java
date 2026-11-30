package com.example.one_stop_network.survey.dto;

import com.example.one_stop_network.survey.enums.QuestionType;
import com.example.one_stop_network.survey.enums.ScoreStyle;

import java.time.Instant;
import java.util.List;

/**
 * 问卷视图（列表 / 详情通用；详情附题目列表，按 sortOrder 升序）。
 */
public record SurveyView(
        Long id,
        String title,
        String description,
        String status,
        Long creatorId,
        String creatorName,
        Boolean bindStudentId,
        Instant deadline,
        Instant publishTime,
        Instant createdAt,
        Long responseCount,
        int questionCount,
        /** 当前登录人是否已提交过该问卷（未登录 / 无需填写的场景为 false） */
        boolean answered,
        /** 服务端判定此刻是否仍在接收答卷（已发布且未到截止时刻） */
        boolean acceptingResponses,
        List<QuestionView> questions) {

    public record QuestionView(
            Long id,
            QuestionType type,
            String title,
            Integer sortOrder,
            Boolean required,
            String description,
            List<String> options,
            Integer scoreMin,
            Integer scoreMax,
            ScoreStyle scoreStyle,
            String allowedFileTypes,
            Integer maxFileSizeMb,
            Integer maxFiles) {
    }
}
