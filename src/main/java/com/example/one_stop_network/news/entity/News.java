package com.example.one_stop_network.news.entity;

import com.example.one_stop_network.news.enums.NewsStatus;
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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * 新闻主体。
 *
 * 规则要点：
 * - 对外只有“草稿/已发布”两种状态，内部保留三级审核工作流（见 {@link NewsStatus}）；
 * - 处于已发布状态时，标题、正文、摘要、封面图、配图、栏目（分类）等全部字段锁定，
 *   后端拒绝修改；调整内容只能删除后重新发布新新闻（新 ID，不关联旧记录）；
 * - 发布人姓名在发布时写入快照（publisherName），后续改名不影响历史展示；
 * - 展示固定携带发布人姓名与发布时间。
 */
@Entity
@Table(name = "news", indexes = {
        @Index(name = "idx_news_column_status", columnList = "column_id,status"),
        @Index(name = "idx_news_status_level", columnList = "status,current_review_level"),
        @Index(name = "idx_news_deadline", columnList = "review_deadline")
})
public class News {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 内部版本号：每次提交审核 +1（用于审核/审计留痕） */
    @Column(nullable = false)
    private Integer version = 0;

    @Column(nullable = false, length = 200)
    private String title;

    /** 摘要 */
    @Column(length = 500)
    private String summary;

    @Column(columnDefinition = "text")
    private String content;

    /** 封面图 URL */
    @Column(length = 512)
    private String coverImageUrl;

    /** 配图 URL 列表（JSON 数组字符串） */
    @Column(columnDefinition = "text")
    private String imageUrls;

    /** 所属栏目（分类）：唯一检索维度，不使用标签 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "column_id", nullable = false)
    private NewsColumn column;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private NewsStatus status = NewsStatus.DRAFT;

    /** 当前审核级别 */
    @Enumerated(EnumType.STRING)
    @Column(name = "current_review_level", length = 32)
    private ReviewLevel currentReviewLevel;

    /** 审核人认领（待审核 → 审核中） */
    private Long claimedById;

    @Column(length = 64)
    private String claimedByName;

    private Instant claimedAt;

    /** 当前级别审核截止时间（超时自动打回） */
    private Instant reviewDeadline;

    /** 本版提交审核时间 */
    private Instant submittedAt;

    @Column(nullable = false)
    private Boolean everRejected = false;

    @Column(nullable = false)
    private Integer rejectCount = 0;

    @Column(length = 1024)
    private String lastRejectComment;

    @Column(nullable = false)
    private Long authorId;

    @Column(nullable = false, length = 64)
    private String authorName;

    /** 发布人（发布时快照，后续改名不影响历史新闻） */
    private Long publisherId;

    @Column(length = 64)
    private String publisherName;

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

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getCoverImageUrl() {
        return coverImageUrl;
    }

    public void setCoverImageUrl(String coverImageUrl) {
        this.coverImageUrl = coverImageUrl;
    }

    public String getImageUrls() {
        return imageUrls;
    }

    public void setImageUrls(String imageUrls) {
        this.imageUrls = imageUrls;
    }

    public NewsColumn getColumn() {
        return column;
    }

    public void setColumn(NewsColumn column) {
        this.column = column;
    }

    public NewsStatus getStatus() {
        return status;
    }

    public void setStatus(NewsStatus status) {
        this.status = status;
    }

    public ReviewLevel getCurrentReviewLevel() {
        return currentReviewLevel;
    }

    public void setCurrentReviewLevel(ReviewLevel currentReviewLevel) {
        this.currentReviewLevel = currentReviewLevel;
    }

    public Long getClaimedById() {
        return claimedById;
    }

    public void setClaimedById(Long claimedById) {
        this.claimedById = claimedById;
    }

    public String getClaimedByName() {
        return claimedByName;
    }

    public void setClaimedByName(String claimedByName) {
        this.claimedByName = claimedByName;
    }

    public Instant getClaimedAt() {
        return claimedAt;
    }

    public void setClaimedAt(Instant claimedAt) {
        this.claimedAt = claimedAt;
    }

    public Instant getReviewDeadline() {
        return reviewDeadline;
    }

    public void setReviewDeadline(Instant reviewDeadline) {
        this.reviewDeadline = reviewDeadline;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(Instant submittedAt) {
        this.submittedAt = submittedAt;
    }

    public Boolean getEverRejected() {
        return everRejected;
    }

    public void setEverRejected(Boolean everRejected) {
        this.everRejected = everRejected;
    }

    public Integer getRejectCount() {
        return rejectCount;
    }

    public void setRejectCount(Integer rejectCount) {
        this.rejectCount = rejectCount;
    }

    public String getLastRejectComment() {
        return lastRejectComment;
    }

    public void setLastRejectComment(String lastRejectComment) {
        this.lastRejectComment = lastRejectComment;
    }

    public Long getAuthorId() {
        return authorId;
    }

    public void setAuthorId(Long authorId) {
        this.authorId = authorId;
    }

    public String getAuthorName() {
        return authorName;
    }

    public void setAuthorName(String authorName) {
        this.authorName = authorName;
    }

    public Long getPublisherId() {
        return publisherId;
    }

    public void setPublisherId(Long publisherId) {
        this.publisherId = publisherId;
    }

    public String getPublisherName() {
        return publisherName;
    }

    public void setPublisherName(String publisherName) {
        this.publisherName = publisherName;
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
