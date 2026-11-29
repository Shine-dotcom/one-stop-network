package com.example.one_stop_network.news.entity;

import com.example.one_stop_network.news.enums.ReviewAction;
import com.example.one_stop_network.news.enums.ReviewLevel;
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
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * 审核记录：逐级审核（第三级 → 第二级 → 第一级）的每一步都留痕，
 * 记录审核级别、审核人、动作（通过/打回）与时间。
 */
@Entity
@Table(name = "news_review_record", indexes = {
        @Index(name = "idx_review_news", columnList = "news_id")
})
public class NewsReviewRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "news_id", nullable = false)
    private News news;

    /** 本次审核所在级别（审核人只能在其当前级别操作） */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ReviewLevel level;

    /** 审核时的新闻版本号（第几版被打回/通过） */
    @Column(nullable = false)
    private Integer version = 0;

    @Column(nullable = false)
    private Long reviewerId;

    @Column(nullable = false, length = 64)
    private String reviewerName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ReviewAction action;

    /** 审核意见（打回原因等） */
    @Column(length = 1024)
    private String comment;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public News getNews() {
        return news;
    }

    public void setNews(News news) {
        this.news = news;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public ReviewLevel getLevel() {
        return level;
    }

    public void setLevel(ReviewLevel level) {
        this.level = level;
    }

    public Long getReviewerId() {
        return reviewerId;
    }

    public void setReviewerId(Long reviewerId) {
        this.reviewerId = reviewerId;
    }

    public String getReviewerName() {
        return reviewerName;
    }

    public void setReviewerName(String reviewerName) {
        this.reviewerName = reviewerName;
    }

    public ReviewAction getAction() {
        return action;
    }

    public void setAction(ReviewAction action) {
        this.action = action;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
