package com.example.one_stop_network.survey.dto;

import com.example.one_stop_network.survey.enums.QuestionType;

import java.time.Instant;
import java.util.List;

/**
 * 问卷视图（列表/详情通用；详情附题目列表）。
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
        List<QuestionView> questions) {

    public record QuestionView(
            Long id,
            QuestionType type,
            String title,
            Integer sortOrder,
            Boolean required,
            List<String> options,
            Integer scoreMin,
            Integer scoreMax,
            Boolean multipleFiles) {
    }
}
