package com.example.one_stop_network.evaluation.grade.domain;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * 成绩导入批次：一个文件对应一个批次，解析后先进入 PARSED，确认后才作为
 * “建周期前的基础数据”使用。保留原始文件名、行列统计与错误摘要，便于回溯。
 */
@Entity
@Table(name = "evaluation_grade_import", indexes = {
        @Index(name = "idx_eval_grade_import_scope", columnList = "academicYear,className,term")
})
public class EvaluationGradeImport {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 32) private String academicYear;
    @Column(nullable = false, length = 128) private String className;
    @Column(length = 16) private String term;
    @Column(length = 255) private String originalFilename;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16) private GradeImportStatus status;
    private int totalRows;
    private int validRows;
    private int errorRows;
    private int unknownStudents;
    @Column(length = 4000) private String errorSummary;
    private Long uploadedBy;
    @Column(nullable = false) private Instant createdAt;
    private Instant confirmedAt;

    /** 软删除：批次、课程行与学生汇总均保留，仅从正常列表/详情中隐藏。 */
    @Column(columnDefinition = "boolean default false") private Boolean deleted = false;
    private Instant deletedAt;
    private Long deletedBy;
    @Column(length = 1000) private String deleteReason;

    public Long getId() { return id; }
    public String getAcademicYear() { return academicYear; }
    public void setAcademicYear(String academicYear) { this.academicYear = academicYear; }
    public String getClassName() { return className; }
    public void setClassName(String className) { this.className = className; }
    public String getTerm() { return term; }
    public void setTerm(String term) { this.term = term; }
    public String getOriginalFilename() { return originalFilename; }
    public void setOriginalFilename(String originalFilename) { this.originalFilename = originalFilename; }
    public GradeImportStatus getStatus() { return status; }
    public void setStatus(GradeImportStatus status) { this.status = status; }
    public int getTotalRows() { return totalRows; }
    public void setTotalRows(int totalRows) { this.totalRows = totalRows; }
    public int getValidRows() { return validRows; }
    public void setValidRows(int validRows) { this.validRows = validRows; }
    public int getErrorRows() { return errorRows; }
    public void setErrorRows(int errorRows) { this.errorRows = errorRows; }
    public int getUnknownStudents() { return unknownStudents; }
    public void setUnknownStudents(int unknownStudents) { this.unknownStudents = unknownStudents; }
    public String getErrorSummary() { return errorSummary; }
    public void setErrorSummary(String errorSummary) { this.errorSummary = errorSummary; }
    public Long getUploadedBy() { return uploadedBy; }
    public void setUploadedBy(Long uploadedBy) { this.uploadedBy = uploadedBy; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getConfirmedAt() { return confirmedAt; }
    public void setConfirmedAt(Instant confirmedAt) { this.confirmedAt = confirmedAt; }
    public boolean isDeleted() { return Boolean.TRUE.equals(deleted); }
    public void setDeleted(Boolean deleted) { this.deleted = deleted; }
    public Instant getDeletedAt() { return deletedAt; }
    public void setDeletedAt(Instant deletedAt) { this.deletedAt = deletedAt; }
    public Long getDeletedBy() { return deletedBy; }
    public void setDeletedBy(Long deletedBy) { this.deletedBy = deletedBy; }
    public String getDeleteReason() { return deleteReason; }
    public void setDeleteReason(String deleteReason) { this.deleteReason = deleteReason; }
}
