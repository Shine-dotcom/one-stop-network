package com.example.one_stop_network.survey.dto;

import com.example.one_stop_network.survey.enums.SurveyFileStatus;

import java.time.Instant;

/**
 * 文件上传题附件视图：学生端轮询 status，READY 后才会随答卷提交。
 */
public record SurveyFileView(
        Long id,
        Long surveyId,
        Long questionId,
        String filename,
        String contentType,
        int size,
        SurveyFileStatus status,
        String failureReason,
        boolean watermarked,
        Instant createdAt) {
}
