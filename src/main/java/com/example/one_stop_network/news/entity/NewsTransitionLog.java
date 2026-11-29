package com.example.one_stop_network.news.entity;

import com.example.one_stop_network.news.enums.NewsStatus;
import com.example.one_stop_network.news.enums.TransitionAction;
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
 * 新闻流转审计日志：每条流转一行，满足“每条流转都要存记录”。
 *
 * 记录内容：操作类型、状态前后值、操作人（提交人/审核人/管理员/系统）、
 * 动作时间、意见（驳回原因必填）、版本号、修改前后差异快照（标题+正文）。
 * 不建立外键，新闻删除后日志仍可追溯。
 */
@Entity
@Table(name = "news_transition_log", indexes = {
        @Index(name = "idx_transition_news", columnList = "news_id")
})
public class NewsTransitionLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "news_id", nullable = false)
    private Long newsId;

    /** 记录时的版本号 */
    @Column(nullable = false)
    private Integer version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private TransitionAction action;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 32)
    private NewsStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", length = 32)
    private NewsStatus toStatus;

    /** 操作人（系统自动操作时 id=0、名称=系统） */
    private Long actorId;

    @Column(length = 64)
    private String actorName;

    /** 操作人角色快照（如 ROLE_TEACHER） */
    @Column(length = 64)
    private String actorRole;

    /** 审核意见 / 驳回原因 / 下线原因等 */
    @Column(length = 1024)
    private String comment;

    /** 修改前差异快照 */
    @Column(name = "before_title", length = 200)
    private String beforeTitle;

    @Column(name = "before_content", columnDefinition = "text")
    private String beforeContent;

    /** 修改后差异快照 */
    @Column(name = "after_title", length = 200)
    private String afterTitle;

    @Column(name = "after_content", columnDefinition = "text")
    private String afterContent;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public Long getId() {
        return id;
    }

    public Long getNewsId() {
        return newsId;
    }

    public void setNewsId(Long newsId) {
        this.newsId = newsId;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public TransitionAction getAction() {
        return action;
    }

    public void setAction(TransitionAction action) {
        this.action = action;
    }

    public NewsStatus getFromStatus() {
        return fromStatus;
    }

    public void setFromStatus(NewsStatus fromStatus) {
        this.fromStatus = fromStatus;
    }

    public NewsStatus getToStatus() {
        return toStatus;
    }

    public void setToStatus(NewsStatus toStatus) {
        this.toStatus = toStatus;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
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

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    public String getBeforeTitle() {
        return beforeTitle;
    }

    public void setBeforeTitle(String beforeTitle) {
        this.beforeTitle = beforeTitle;
    }

    public String getBeforeContent() {
        return beforeContent;
    }

    public void setBeforeContent(String beforeContent) {
        this.beforeContent = beforeContent;
    }

    public String getAfterTitle() {
        return afterTitle;
    }

    public void setAfterTitle(String afterTitle) {
        this.afterTitle = afterTitle;
    }

    public String getAfterContent() {
        return afterContent;
    }

    public void setAfterContent(String afterContent) {
        this.afterContent = afterContent;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
