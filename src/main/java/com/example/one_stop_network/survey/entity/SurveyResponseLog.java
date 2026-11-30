package com.example.one_stop_network.survey.entity;

import com.example.one_stop_network.survey.enums.ResponseLogAction;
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
 * 答卷操作日志：每次草稿保存、正式提交、管理员撤回都写一行，只追加不修改。
 *
 * <p>与答卷行分开存储，保证「以最后一次为准」的同时每次动作都可追溯；
 * 撤回要求管理员填写原因，撤回与重填在日志中前后相接。</p>
 */
@Entity
@Table(name = "survey_response_log", indexes = {
        @Index(name = "idx_response_log_survey", columnList = "survey_id"),
        @Index(name = "idx_response_log_response", columnList = "response_id,created_at")
})
public class SurveyResponseLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "survey_id", nullable = false)
    private Long surveyId;

    @Column(name = "response_id", nullable = false)
    private Long responseId;

    /** 提交时该答卷绑定的学号（非绑定学号的问卷为空） */
    @Column(name = "student_no", length = 32)
    private String studentNo;

    @Column(name = "respondent_id", nullable = false)
    private Long respondentId;

    @Column(name = "respondent_name", length = 64)
    private String respondentName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ResponseLogAction action;

    /** 操作人（学生本人或撤回的管理员） */
    @Column(name = "actor_id", nullable = false)
    private Long actorId;

    @Column(name = "actor_account", length = 64)
    private String actorAccount;

    @Column(name = "actor_name", length = 64)
    private String actorName;

    /** 操作人角色快照：STUDENT / TEACHER / ADMIN / SUPER_ADMIN */
    @Column(name = "actor_role", length = 32)
    private String actorRole;

    @Column(length = 500)
    private String reason;

    /** 本次写入的答案条数，便于审计核对内容是否随草稿变化 */
    @Column(name = "answer_count")
    private Integer answerCount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) this.createdAt = Instant.now();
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

    public Long getResponseId() {
        return responseId;
    }

    public void setResponseId(Long responseId) {
        this.responseId = responseId;
    }

    public String getStudentNo() {
        return studentNo;
    }

    public void setStudentNo(String studentNo) {
        this.studentNo = studentNo;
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

    public ResponseLogAction getAction() {
        return action;
    }

    public void setAction(ResponseLogAction action) {
        this.action = action;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }

    public String getActorAccount() {
        return actorAccount;
    }

    public void setActorAccount(String actorAccount) {
        this.actorAccount = actorAccount;
    }

    public String getActorName() {
        return actorName;
    }

    public void setActorName(String actorName) {
        this.actorName = actorName;
    }

    public String getActorRole() {
        return actorRole;
    }

    public void setActorRole(String actorRole) {
        this.actorRole = actorRole;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Integer getAnswerCount() {
        return answerCount;
    }

    public void setAnswerCount(Integer answerCount) {
        this.answerCount = answerCount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
