package com.example.one_stop_network.survey.entity;

import com.example.one_stop_network.survey.enums.SurveyResponseStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/**
 * 一份答卷（一人一份，始终只有一行）。
 *
 * <ul>
 *   <li>绑定学号的问卷：以学号为唯一身份，(survey_id, student_no) 唯一；</li>
 *   <li>其余问卷：以登录用户为唯一身份，(survey_id, respondent_id) 唯一；</li>
 *   <li>草稿反复保存只更新本行；正式提交后本行转为 SUBMITTED 定稿；</li>
 *   <li>管理员撤回后转为 WITHDRAWN，学生重填时沿用同一行，不产生第二条记录；</li>
 *   <li>每次草稿保存、提交、撤回都写入 {@link SurveyResponseLog}。</li>
 * </ul>
 */
@Entity
@Table(name = "survey_response",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_response_survey_student", columnNames = {"survey_id", "student_no"}),
                @UniqueConstraint(name = "uk_response_survey_respondent", columnNames = {"survey_id", "respondent_id"})
        },
        indexes = {
                @Index(name = "idx_response_survey", columnList = "survey_id")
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

    /** 绑定学号时记录学号（来自登录态绑定的学生库档案，不接受前端传入） */
    @Column(name = "student_no", length = 32)
    private String studentNo;

    /** 状态；历史数据默认已提交 */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16, columnDefinition = "varchar(16) default 'SUBMITTED'")
    private SurveyResponseStatus status = SurveyResponseStatus.DRAFT;

    /** 首次正式提交时间；草稿状态下为空 */
    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** 最近一次管理员撤回时间 */
    @Column(name = "withdrawn_at")
    private Instant withdrawnAt;

    /** 最近一次管理员撤回人（账号快照） */
    @Column(name = "withdrawn_by", length = 64)
    private String withdrawnBy;

    @Column(name = "withdraw_reason", length = 500)
    private String withdrawReason;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (this.status == null) this.status = SurveyResponseStatus.DRAFT;
        if (this.updatedAt == null) this.updatedAt = now;
        if (this.status == SurveyResponseStatus.SUBMITTED && this.submittedAt == null) {
            this.submittedAt = now;
        }
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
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

    public SurveyResponseStatus getStatus() {
        return status;
    }

    public void setStatus(SurveyResponseStatus status) {
        this.status = status;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(Instant submittedAt) {
        this.submittedAt = submittedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Instant getWithdrawnAt() {
        return withdrawnAt;
    }

    public void setWithdrawnAt(Instant withdrawnAt) {
        this.withdrawnAt = withdrawnAt;
    }

    public String getWithdrawnBy() {
        return withdrawnBy;
    }

    public void setWithdrawnBy(String withdrawnBy) {
        this.withdrawnBy = withdrawnBy;
    }

    public String getWithdrawReason() {
        return withdrawReason;
    }

    public void setWithdrawReason(String withdrawReason) {
        this.withdrawReason = withdrawReason;
    }
}
