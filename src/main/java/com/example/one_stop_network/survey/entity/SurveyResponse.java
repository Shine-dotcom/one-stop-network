package com.example.one_stop_network.survey.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * 一份答卷（一次提交）。
 *
 * - 绑定学号的问卷：respondentId + studentNo 唯一，一人一份（数据库/服务层双重防重复）；
 * - 问卷物理删除时，答卷与答案同步清除。
 */
@Entity
@Table(name = "survey_response", indexes = {
        @Index(name = "idx_response_survey", columnList = "survey_id"),
        @Index(name = "idx_response_survey_respondent", columnList = "survey_id,respondent_id", unique = false),
        @Index(name = "idx_response_survey_student", columnList = "survey_id,student_no")
})
public class SurveyResponse {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "survey_id", nullable = false)
    private Long surveyId;

    /** 答卷人用户 ID */
    @Column(name = "respondent_id", nullable = false)
    private Long respondentId;

    /** 答卷人姓名快照 */
    @Column(nullable = false, length = 64)
    private String respondentName;

    /** 绑定学号时记录学号（唯一性校验依据） */
    @Column(name = "student_no", length = 32)
    private String studentNo;

    @Column(nullable = false, updatable = false)
    private Instant submittedAt;

    @PrePersist
    void onCreate() {
        this.submittedAt = Instant.now();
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

    public Long getRespondentId() {
        return respondentId;
    }

    public void setRespondentId(Long respondentId) {
        this.respondentId = respondentId;
    }

    public String getRespondentName() {
        return respondentName;
    }

    public void setRespondentName(String respondentName) {
        this.respondentName = respondentName;
    }

    public String getStudentNo() {
        return studentNo;
    }

    public void setStudentNo(String studentNo) {
        this.studentNo = studentNo;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }
}
