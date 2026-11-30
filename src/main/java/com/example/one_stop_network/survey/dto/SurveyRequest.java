package com.example.one_stop_network.survey.dto;

import com.example.one_stop_network.survey.enums.QuestionType;

import java.util.List;

/**
 * 创建/编辑问卷请求（含题目整体提交，支持拖拽排序后一次保存）。
 */
public record SurveyRequest(
        String title,
        String description,
        Boolean bindStudentId,
        /** ISO-8601，可空 */
        String deadline,
        List<QuestionItem> questions) {

    /**
     * 题目项：sortOrder 由前端按拖拽后的顺序传入。
     */
    public record QuestionItem(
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
