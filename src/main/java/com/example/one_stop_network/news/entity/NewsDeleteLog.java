package com.example.one_stop_network.news.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * 新闻删除日志（独立持久化，不可篡改、不可删除）。
 *
 * 新闻本体删除后，日志保留并独立存在；仅允许新增，不提供修改/删除入口。
 * 字段严格对应规则：
 *   日志 ID、被删新闻 ID、被删新闻标题快照、删除人用户 ID、删除人账号、
 *   删除人姓名快照、删除时间（精确到秒，服务器本地时间）、删除原因（必填）。
 */
@Entity
@Table(name = "news_delete_log")
public class NewsDeleteLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 被删新闻 ID */
    @Column(nullable = false)
    private Long newsId;

    /** 删除时标题快照（便于审计检索） */
    @Column(nullable = false, length = 200)
    private String newsTitle;

    /** 删除人用户 ID */
    @Column(nullable = false)
    private Long deletedById;

    /** 删除人账号 */
    @Column(nullable = false, length = 64)
    private String deletedByAccount;

    /** 删除人姓名快照 */
    @Column(nullable = false, length = 64)
    private String deletedByName;

    /** 删除时间：服务器本地时间，精确到秒 */
    @Column(nullable = false, updatable = false)
    private LocalDateTime deletedAt;

    /** 删除原因（必填） */
    @Column(nullable = false, length = 512)
    private String reason;

    @PrePersist
    void onCreate() {
        if (this.deletedAt == null) {
            this.deletedAt = LocalDateTime.now().withNano(0);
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

    public String getNewsTitle() {
        return newsTitle;
    }

    public void setNewsTitle(String newsTitle) {
        this.newsTitle = newsTitle;
    }

    public Long getDeletedById() {
        return deletedById;
    }

    public void setDeletedById(Long deletedById) {
        this.deletedById = deletedById;
    }

    public String getDeletedByAccount() {
        return deletedByAccount;
    }

    public void setDeletedByAccount(String deletedByAccount) {
        this.deletedByAccount = deletedByAccount;
    }

    public String getDeletedByName() {
        return deletedByName;
    }

    public void setDeletedByName(String deletedByName) {
        this.deletedByName = deletedByName;
    }

    public LocalDateTime getDeletedAt() {
        return deletedAt;
    }

    public void setDeletedAt(LocalDateTime deletedAt) {
        this.deletedAt = deletedAt;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
