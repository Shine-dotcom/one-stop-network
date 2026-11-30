package com.example.one_stop_network.evaluation.export;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * 服务端生成的导出文件。前端先创建导出任务，再通过一次性下载链接取回，
 * 避免在浏览器侧拼装清单，也便于导出留痕与过期控制。
 */
@Entity
@Table(name = "evaluation_export_file", indexes = @Index(name = "idx_eval_export_file_id", columnList = "fileId"))
public class EvaluationExportFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 64)
    private String fileId;

    @Column(nullable = false, length = 255)
    private String filename;

    @Column(nullable = false, length = 128)
    private String contentType;

    @Column(nullable = false, columnDefinition = "bytea")
    private byte[] content;

    @Column(nullable = false)
    private Long exporterId;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant expiresAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getFileId() { return fileId; }
    public void setFileId(String fileId) { this.fileId = fileId; }
    public String getFilename() { return filename; }
    public void setFilename(String filename) { this.filename = filename; }
    public String getContentType() { return contentType; }
    public void setContentType(String contentType) { this.contentType = contentType; }
    public byte[] getContent() { return content; }
    public void setContent(byte[] content) { this.content = content; }
    public Long getExporterId() { return exporterId; }
    public void setExporterId(Long exporterId) { this.exporterId = exporterId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
}
