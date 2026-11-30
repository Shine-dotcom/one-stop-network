package com.example.one_stop_network.survey.entity;

import com.example.one_stop_network.survey.enums.SurveyFileStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * 文件上传题的答卷附件。
 *
 * 与综测材料一致：图片 / PDF 只保存水印后的副本，上传事务提交后异步叠加水印；
 * 其它文档类型无法水印，直接留存原文件并置为 READY。
 * 原文在水印任务执行完即丢弃，不落库。
 */
@Entity
@Table(name = "survey_file", indexes = {
        @Index(name = "idx_survey_file_survey", columnList = "survey_id"),
        @Index(name = "idx_survey_file_question", columnList = "question_id"),
        @Index(name = "idx_survey_file_uploader", columnList = "uploader_id")
})
public class SurveyFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "survey_id", nullable = false)
    private Long surveyId;

    @Column(name = "question_id", nullable = false)
    private Long questionId;

    @Column(name = "uploader_id", nullable = false)
    private Long uploaderId;

    @Column(nullable = false, length = 200)
    private String filename;

    @Column(nullable = false, length = 128)
    private String contentType;

    /** 水印后（或原样保存）的二进制内容；PROCESSING / FAILED 时为空。 */
    @Column(columnDefinition = "bytea")
    private byte[] content;

    private Integer size;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private SurveyFileStatus status = SurveyFileStatus.PROCESSING;

    @Column(length = 300)
    private String failureReason;

    /** 异步水印任务令牌：同一文件被连续覆盖时，旧任务不得写回。 */
    @Column(length = 36)
    private String uploadToken;

    /** 是否经过水印服务（图片 / PDF 为 true，普通文档为 false）。 */
    @Column(nullable = false)
    private Boolean watermarked = false;

    private Instant watermarkedAt;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public void markReady(byte[] bytes, String contentType, boolean watermarked) {
        this.content = bytes;
        this.contentType = contentType;
        this.size = bytes.length;
        this.status = SurveyFileStatus.READY;
        this.failureReason = null;
        this.watermarked = watermarked;
        this.watermarkedAt = Instant.now();
    }

    public void markFailed(String reason) {
        this.status = SurveyFileStatus.FAILED;
        this.failureReason = reason == null || reason.isBlank() ? "水印生成失败，请重新上传" : reason;
        this.content = new byte[0];
        this.size = 0;
    }

    public Long getId() {
        return id;
    }

    public Long getSurveyId() {
        return surveyId;
    }

    public void setSurveyId(Long surveyId) {
        this.surveyId = surveyId;
    }

    public Long getQuestionId() {
        return questionId;
    }

    public void setQuestionId(Long questionId) {
        this.questionId = questionId;
    }

    public Long getUploaderId() {
        return uploaderId;
    }

    public void setUploaderId(Long uploaderId) {
        this.uploaderId = uploaderId;
    }

    public String getFilename() {
        return filename;
    }

    public void setFilename(String filename) {
        this.filename = filename;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public byte[] getContent() {
        return content;
    }

    public Integer getSize() {
        return size;
    }

    public SurveyFileStatus getStatus() {
        return status;
    }

    public void setStatus(SurveyFileStatus status) {
        this.status = status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public String getUploadToken() {
        return uploadToken;
    }

    public void setUploadToken(String uploadToken) {
        this.uploadToken = uploadToken;
    }

    public Boolean getWatermarked() {
        return watermarked;
    }

    public void setWatermarked(Boolean watermarked) {
        this.watermarked = watermarked;
    }

    public Instant getWatermarkedAt() {
        return watermarkedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
