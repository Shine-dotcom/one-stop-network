package com.example.one_stop_network.survey.dto;

import com.example.one_stop_network.survey.enums.QuestionType;
import com.example.one_stop_network.survey.enums.ScoreStyle;

import java.util.List;

/**
 * 创建/编辑问卷请求（题目整体提交，按拖拽后的顺序一次性保存）。
 *
 * 每个题目的 id：新建题目为空，编辑既有题目时必填，
 * 后端据此原地更新而不是删除重建，保证已作答数据仍指向同一题。
 */
public record SurveyRequest(
        String title,
        String description,
        Boolean bindStudentId,
        /** ISO-8601，可空 */
        String deadline,
        List<QuestionItem> questions) {

    /**
     * 题目项：sortOrder 由前端按拖拽后的顺序传入，后端会重排为 1..n。
     */
    public record QuestionItem(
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
