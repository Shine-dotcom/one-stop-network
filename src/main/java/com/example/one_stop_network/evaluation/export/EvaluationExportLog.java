package com.example.one_stop_network.evaluation.export;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * 导出审计日志：只追加，不提供更新或删除入口。
 *
 * <p>记录导出人角色与账号、导出时间、筛选条件、导出字段范围、条目数量与文件标识，
 * 满足申报清单导出留痕与管理员检索审计要求。</p>
 */
@Entity
@Table(name = "evaluation_export_log", indexes = {
        @Index(name = "idx_eval_export_log_created", columnList = "createdAt"),
        @Index(name = "idx_eval_export_log_file", columnList = "fileId")
})
public class EvaluationExportLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 交付文件的唯一标识；旧版直接下载的 CSV 也会生成一个仅用于留痕的标识。 */
    @Column(nullable = false, unique = true, length = 64)
    private String fileId;

    /** SUBMISSION_LIST / TRANSITION_LIST / SCORE_LIST / LEGACY_CSV。 */
    @Column(nullable = false, length = 32)
    private String exportType;

    @Column(nullable = false)
    private Long exporterId;

    @Column(nullable = false, length = 64)
    private String exporterAccount;

    @Column(length = 64)
    private String exporterName;

    /** 导出时的角色快照，多个角色以逗号分隔。 */
    @Column(length = 255)
    private String exporterRole;

    @Column(length = 1000)
    private String filters;

    @Column(length = 1000)
    private String fieldScope;

    private int rowCount;

    @Column(length = 255)
    private String filename;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    /** 审计日志不可篡改：任何更新尝试都直接失败。 */
    @PreUpdate
    void rejectUpdate() {
        throw new IllegalStateException("导出审计日志不可修改");
    }

    @PreRemove
    void rejectRemove() {
        throw new IllegalStateException("导出审计日志不可删除");
    }

    public Long getId() { return id; }
    public String getFileId() { return fileId; }
    public void setFileId(String fileId) { this.fileId = fileId; }
    public String getExportType() { return exportType; }
    public void setExportType(String exportType) { this.exportType = exportType; }
    public Long getExporterId() { return exporterId; }
    public void setExporterId(Long exporterId) { this.exporterId = exporterId; }
    public String getExporterAccount() { return exporterAccount; }
    public void setExporterAccount(String exporterAccount) { this.exporterAccount = exporterAccount; }
    public String getExporterName() { return exporterName; }
    public void setExporterName(String exporterName) { this.exporterName = exporterName; }
    public String getExporterRole() { return exporterRole; }
    public void setExporterRole(String exporterRole) { this.exporterRole = exporterRole; }
    public String getFilters() { return filters; }
    public void setFilters(String filters) { this.filters = filters; }
    public String getFieldScope() { return fieldScope; }
    public void setFieldScope(String fieldScope) { this.fieldScope = fieldScope; }
    public int getRowCount() { return rowCount; }
    public void setRowCount(int rowCount) { this.rowCount = rowCount; }
    public String getFilename() { return filename; }
    public void setFilename(String filename) { this.filename = filename; }
    public Instant getCreatedAt() { return createdAt; }
}
