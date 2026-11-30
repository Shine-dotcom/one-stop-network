package com.example.one_stop_network.survey.entity;

import com.example.one_stop_network.survey.enums.QuestionType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * 问卷题目。
 *
 * - sortOrder：题目顺序，前端自由拖拽调整顺序后整体提交；
 * - options：单选/多选的选项列表（JSON 数组字符串）；
 * - required：必填项，发布前自动校验、提交答卷时校验；
 * - scoreMin/scoreMax：打分题的分值范围；
 * - 文件上传题（FILE）答卷文件存 SurveyAnswer.fileId。
 */
@Entity
@Table(name = "survey_question", indexes = {
        @Index(name = "idx_question_survey_sort", columnList = "survey_id,sort_order")
})
public class SurveyQuestion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "survey_id", nullable = false)
    private Survey survey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private QuestionType type;

    @Column(nullable = false, length = 500)
    private String title;

    /** 题目顺序（拖拽排序后重排） */
    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder;

    @Column(nullable = false)
    private Boolean required = false;

    /** 选项列表（JSON 数组字符串，单选/多选使用） */
    @Lob
    @Column(columnDefinition = "text")
    private String options;

    /** 打分题最小分 */
    private Integer scoreMin;

    /** 打分题最大分 */
    private Integer scoreMax;

    /** 是否允许上传多个文件 */
    @Column(nullable = false)
    private Boolean multipleFiles = false;

    public Long getId() {
        return id;
    }

    public Survey getSurvey() {
        return survey;
    }

    public void setSurvey(Survey survey) {
        this.survey = survey;
    }

    public QuestionType getType() {
        return type;
    }

    public void setType(QuestionType type) {
        this.type = type;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Integer getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
    }

    public Boolean getRequired() {
        return required;
    }

    public void setRequired(Boolean required) {
        this.required = required;
    }

    public String getOptions() {
        return options;
    }

    public void setOptions(String options) {
        this.options = options;
    }

    public Integer getScoreMin() {
        return scoreMin;
    }

    public void setScoreMin(Integer scoreMin) {
        this.scoreMin = scoreMin;
    }

    public Integer getScoreMax() {
        return scoreMax;
    }

    public void setScoreMax(Integer scoreMax) {
        this.scoreMax = scoreMax;
    }

    public Boolean getMultipleFiles() {
        return multipleFiles;
    }

    public void setMultipleFiles(Boolean multipleFiles) {
        this.multipleFiles = multipleFiles;
    }
}
