package com.example.one_stop_network.news.file;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * 新闻附件 / 正文图片。
 *
 * 上传时 newsId 为空（草稿尚未保存），保存新闻时统一绑定；
 * 单篇新闻的正文图片合计受 15MB 限制，附件禁止 WPS 三件套。
 */
@Entity
@Table(name = "news_file", indexes = {
        @Index(name = "idx_news_file_news", columnList = "newsId"),
        @Index(name = "idx_news_file_uploader", columnList = "uploaderId")
})
public class NewsFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 绑定的新闻 ID；上传后未保存时为空 */
    private Long newsId;

    @Column(nullable = false)
    private Long uploaderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private NewsFileKind kind;

    /** 原始文件名（已去除路径与危险字符） */
    @Column(nullable = false, length = 255)
    private String originalName;

    @Column(nullable = false, length = 128)
    private String contentType;

    @Column(nullable = false)
    private Long size;

    @Column(nullable = false, columnDefinition = "bytea")
    private byte[] content;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected NewsFile() {
    }

    public NewsFile(NewsFileKind kind, String originalName, String contentType,
                    Long size, byte[] content, Long uploaderId) {
        this.kind = kind;
        this.originalName = originalName;
        this.contentType = contentType;
        this.size = size;
        this.content = content;
        this.uploaderId = uploaderId;
        this.createdAt = Instant.now();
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

    public Long getUploaderId() {
        return uploaderId;
    }

    public NewsFileKind getKind() {
        return kind;
    }

    public String getOriginalName() {
        return originalName;
    }

    public String getContentType() {
        return contentType;
    }

    public Long getSize() {
        return size;
    }

    public byte[] getContent() {
        return content;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
