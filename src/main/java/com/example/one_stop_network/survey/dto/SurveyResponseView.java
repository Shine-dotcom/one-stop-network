package com.example.one_stop_network.survey.dto;

import java.time.Instant;
import java.util.List;

/**
 * 一份答卷的视图（学生回显 / 创建者与管理员查看）。
 *
 * @param status 答卷状态：DRAFT 草稿 / SUBMITTED 已提交 / WITHDRAWN 已撤回
 */
public record SurveyResponseView(
        Long id,
        Long surveyId,
        String respondentName,
        String studentNo,
        String status,
        String statusLabel,
        Instant submittedAt,
        Instant updatedAt,
        Instant withdrawnAt,
        String withdrawnBy,
        String withdrawReason,
        List<AnswerView> answers) {

    public record AnswerView(
            Long questionId,
            String questionTitle,
            String type,
            /** 单选题选中项下标（草稿回填直接用） */
            Integer optionIndex,
            /** 多选题选中项下标（草稿回填直接用） */
            List<Integer> optionIndexes,
            /** 单选题选中项文本 */
            String optionText,
            /** 多选题选中项文本 */
            List<String> optionTexts,
            String textContent,
            Integer scoreValue,
            List<FileView> files) {
    }

    public record FileView(Long id, String filename, String contentType, int size, String status) {
    }
}
