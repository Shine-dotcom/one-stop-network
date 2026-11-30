package com.example.one_stop_network.survey.entity;

import com.example.one_stop_network.survey.enums.QuestionType;
import com.example.one_stop_network.survey.enums.ScoreStyle;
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
 * - sortOrder：题目序号，前端自由拖拽调整顺序后按新顺序持久化；
 * - type：题型在创建时选定，编辑时不允许直接转换（避免已作答数据错乱）；
 * - options：单选/多选的选项列表（JSON 数组字符串）；
 * - required：必填项，发布前校验、提交答卷时校验；
 * - description：题目说明，可选；
 * - scoreMin/scoreMax/scoreStyle：打分题的分值范围与呈现方式；
 * - allowedFileTypes/maxFileSizeMb/maxFiles：文件上传题的类型、单文件大小与份数限制；
 * - 文件上传题（FILE）的答卷文件存 survey_file，答卷里引用文件 ID。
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

    /** 题目说明（题干下方补充文字） */
    @Column(length = 500)
    private String description;

    /** 选项列表（JSON 数组字符串，单选/多选使用） */
    @Lob
    @Column(columnDefinition = "text")
    private String options;

    /** 打分题最小分 */
    private Integer scoreMin;

    /** 打分题最大分 */
    private Integer scoreMax;

    /** 打分题呈现方式：星级 / 滑块 / 数字输入 */
    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private ScoreStyle scoreStyle = ScoreStyle.STAR;

    /** 文件上传题允许的扩展名（逗号分隔，小写，不含点） */
    @Column(length = 200)
    private String allowedFileTypes;

    /** 文件上传题单个文件大小上限（MB） */
    private Integer maxFileSizeMb;

    /** 文件上传题最多上传份数 */
    private Integer maxFiles;

    /** 历史字段：是否允许多文件，等价于 maxFiles &gt; 1，保留以兼容已有表结构。 */
    @Column(name = "multiple_files", nullable = false)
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

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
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

    public ScoreStyle getScoreStyle() {
        return scoreStyle;
    }

    public void setScoreStyle(ScoreStyle scoreStyle) {
        this.scoreStyle = scoreStyle;
    }

    public String getAllowedFileTypes() {
        return allowedFileTypes;
    }

    public void setAllowedFileTypes(String allowedFileTypes) {
        this.allowedFileTypes = allowedFileTypes;
    }

    public Integer getMaxFileSizeMb() {
        return maxFileSizeMb;
    }

    public void setMaxFileSizeMb(Integer maxFileSizeMb) {
        this.maxFileSizeMb = maxFileSizeMb;
    }

    public Integer getMaxFiles() {
        return maxFiles;
    }

    public void setMaxFiles(Integer maxFiles) {
        this.maxFiles = maxFiles;
    }

    public Boolean getMultipleFiles() {
        return multipleFiles;
    }

    public void setMultipleFiles(Boolean multipleFiles) {
        this.multipleFiles = multipleFiles;
    }
}
