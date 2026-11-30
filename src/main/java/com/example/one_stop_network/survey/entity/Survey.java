package com.example.one_stop_network.survey.entity;

import com.example.one_stop_network.survey.enums.SurveyStatus;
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

import java.time.Instant;

/**
 * 问卷主体。
 *
 * 规则要点（模块三）：
 * - 可见性：仅问卷创建者与管理员可见（列表/详情/报表均按此管控）；
 * - 绑定学号限制：bindStudentId=true 时一人一份，防止重复填报；
 * - 截止时间：到达 deadline 自动关闭（见 SurveyScheduler），不再接收答卷；
 * - 删除：物理删除，答卷（SurveyResponse/SurveyAnswer）同步清除；
 * - 校验：发布前自动校验必填项（SurveyService.validateForPublish）。
 */
@Entity
@Table(name = "survey", indexes = {
        @Index(name = "idx_survey_creator_status", columnList = "creator_id,status"),
        @Index(name = "idx_survey_deadline", columnList = "deadline")
})
public class Survey {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 500)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private SurveyStatus status = SurveyStatus.DRAFT;

    /** 创建者（问卷仅创建者与管理员可见） */
    @Column(name = "creator_id", nullable = false)
    private Long creatorId;

    /** 创建者姓名快照 */
    @Column(nullable = false, length = 64)
    private String creatorName;

    /** 是否绑定学号限制（一人一份，防止重复填报） */
    @Column(name = "bind_student_id", nullable = false)
    private Boolean bindStudentId = false;

    /** 截止时间；到达后自动关闭，不再接收答卷 */
    private Instant deadline;

    private Instant publishTime;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public SurveyStatus getStatus() {
        return status;
    }

    public void setStatus(SurveyStatus status) {
        this.status = status;
    }

    public Long getCreatorId() {
        return creatorId;
    }

    public void setCreatorId(Long creatorId) {
        this.creatorId = creatorId;
    }

    public String getCreatorName() {
        return creatorName;
    }

    public void setCreatorName(String creatorName) {
        this.creatorName = creatorName;
    }

    public Boolean getBindStudentId() {
        return bindStudentId;
    }

    public void setBindStudentId(Boolean bindStudentId) {
        this.bindStudentId = bindStudentId;
    }

    public Instant getDeadline() {
        return deadline;
    }

    /**
     * 是否已到截止时刻。到达截止时刻即视为截止，边界值也按「不可再提交」处理，
     * 避免截止瞬间的并发请求被写入答卷。
     */
    public boolean isDeadlineReached(Instant now) {
        return deadline != null && !now.isBefore(deadline);
    }

    /** 当前时刻是否仍在接收答卷：已发布且未到截止时刻。 */
    public boolean acceptsResponses(Instant now) {
        return status == SurveyStatus.PUBLISHED && !isDeadlineReached(now);
    }

    public void setDeadline(Instant deadline) {
        this.deadline = deadline;
    }

    public Instant getPublishTime() {
        return publishTime;
    }

    public void setPublishTime(Instant publishTime) {
        this.publishTime = publishTime;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
