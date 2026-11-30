package com.example.one_stop_network.survey.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

/**
 * 答卷中单题答案。
 *
 * 按题型约定：
 * - SINGLE_CHOICE：optionIndex 存选中选项下标；
 * - MULTI_CHOICE：optionIndexes 存 JSON 数组（多个下标）；
 * - TEXT：textContent 存填空内容；
 * - SCORE：scoreValue 存分值；
 * - FILE：fileId 关联上传文件（可多个，存 JSON 数组）。
 */
@Entity
@Table(name = "survey_answer", indexes = {
        @Index(name = "idx_answer_response", columnList = "response_id"),
        @Index(name = "idx_answer_question", columnList = "question_id")
})
public class SurveyAnswer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "response_id", nullable = false)
    private Long responseId;

    @Column(name = "question_id", nullable = false)
    private Long questionId;

    /** 单选：选中选项下标 */
    private Integer optionIndex;

    /** 多选：选中选项下标 JSON 数组 */
    @Lob
    @Column(name = "option_indexes", columnDefinition = "text")
    private String optionIndexes;

    /** 填空内容 */
    @Lob
    @Column(name = "text_content", columnDefinition = "text")
    private String textContent;

    /** 打分分值 */
    @Column(name = "score_value")
    private Integer scoreValue;

    /** 上传文件 ID（JSON 数组字符串，关联系统文件存储） */
    @Column(name = "file_ids", columnDefinition = "text")
    private String fileIds;

    public Long getId() {
        return id;
    }

    public Long getResponseId() {
        return responseId;
    }

    public void setResponseId(Long responseId) {
        this.responseId = responseId;
    }

    public Long getQuestionId() {
        return questionId;
    }

    public void setQuestionId(Long questionId) {
        this.questionId = questionId;
    }

    public Integer getOptionIndex() {
        return optionIndex;
    }

    public void setOptionIndex(Integer optionIndex) {
        this.optionIndex = optionIndex;
    }

    public String getOptionIndexes() {
        return optionIndexes;
    }

    public void setOptionIndexes(String optionIndexes) {
        this.optionIndexes = optionIndexes;
    }

    public String getTextContent() {
        return textContent;
    }

    public void setTextContent(String textContent) {
        this.textContent = textContent;
    }

    public Integer getScoreValue() {
        return scoreValue;
    }

    public void setScoreValue(Integer scoreValue) {
        this.scoreValue = scoreValue;
    }

    public String getFileIds() {
        return fileIds;
    }

    public void setFileIds(String fileIds) {
        this.fileIds = fileIds;
    }
}
