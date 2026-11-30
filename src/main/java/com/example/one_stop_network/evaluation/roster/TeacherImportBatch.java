package com.example.one_stop_network.evaluation.roster;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * 师生档案导入批次（教师名单）。
 *
 * <p>与学生名单导入共用同一套“校验 → 预览 → 确认”流程、幂等与全量覆盖规则，
 * 复用 {@link ImportMode}、{@link DuplicatePolicy}、{@link StudentImportStatus} 与
 * {@link RowAction} 枚举，保证两个档案的操作语义一致。</p>
 */
@Entity
@Table(name = "teacher_import_batch")
public class TeacherImportBatch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 255)
    private String originalFilename;

    @Column(nullable = false, length = 64)
    private String fileSha256;

    @Column(nullable = false)
    private long fileSize;

    @Column(length = 512)
    private String storedPath;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ImportMode mode = ImportMode.INCREMENTAL;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private DuplicatePolicy duplicatePolicy = DuplicatePolicy.SKIP;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private StudentImportStatus status = StudentImportStatus.PARSED;

    @Column(nullable = false)
    private int totalRows;
    @Column(nullable = false)
    private int newRows;
    @Column(nullable = false)
    private int updateRows;
    @Column(nullable = false)
    private int skipRows;
    @Column(nullable = false)
    private int errorRows;
    @Column(nullable = false)
    private int removeRows;

    @Column(nullable = false)
    private int createdRows;
    @Column(nullable = false)
    private int updatedRows;
    @Column(nullable = false)
    private int skippedRows;
    @Column(nullable = false)
    private int removedRows;

    @Column(length = 4000)
    private String errorSummary;

    @Column(length = 1000)
    private String note;

    private Long uploadedBy;
    @Column(length = 64)
    private String uploadedByName;
    @Column(nullable = false)
    private Instant createdAt;
    private Instant confirmedAt;
    private Long confirmedBy;

    /** 撤销入库：撤销时间与撤销人，以及本次撤销回滚的具体条数。 */
    private Instant rolledBackAt;
    private Long rolledBackBy;
    @Column(length = 64)
    private String rolledBackByName;
    @Column(length = 1000)
    private String rollbackReason;
    @Column(nullable = false, columnDefinition = "int default 0")
    private int rolledBackCreatedRows;
    @Column(nullable = false, columnDefinition = "int default 0")
    private int rolledBackUpdatedRows;
    @Column(nullable = false, columnDefinition = "int default 0")
    private int rolledBackRemovedRows;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getOriginalFilename() { return originalFilename; }
    public void setOriginalFilename(String originalFilename) { this.originalFilename = originalFilename; }
    public String getFileSha256() { return fileSha256; }
    public void setFileSha256(String fileSha256) { this.fileSha256 = fileSha256; }
    public long getFileSize() { return fileSize; }
    public void setFileSize(long fileSize) { this.fileSize = fileSize; }
    public String getStoredPath() { return storedPath; }
    public void setStoredPath(String storedPath) { this.storedPath = storedPath; }
    public ImportMode getMode() { return mode; }
    public void setMode(ImportMode mode) { this.mode = mode; }
    public DuplicatePolicy getDuplicatePolicy() { return duplicatePolicy; }
    public void setDuplicatePolicy(DuplicatePolicy duplicatePolicy) { this.duplicatePolicy = duplicatePolicy; }
    public StudentImportStatus getStatus() { return status; }
    public void setStatus(StudentImportStatus status) { this.status = status; }
    public int getTotalRows() { return totalRows; }
    public void setTotalRows(int totalRows) { this.totalRows = totalRows; }
    public int getNewRows() { return newRows; }
    public void setNewRows(int newRows) { this.newRows = newRows; }
    public int getUpdateRows() { return updateRows; }
    public void setUpdateRows(int updateRows) { this.updateRows = updateRows; }
    public int getSkipRows() { return skipRows; }
    public void setSkipRows(int skipRows) { this.skipRows = skipRows; }
    public int getErrorRows() { return errorRows; }
    public void setErrorRows(int errorRows) { this.errorRows = errorRows; }
    public int getRemoveRows() { return removeRows; }
    public void setRemoveRows(int removeRows) { this.removeRows = removeRows; }
    public int getCreatedRows() { return createdRows; }
    public void setCreatedRows(int createdRows) { this.createdRows = createdRows; }
    public int getUpdatedRows() { return updatedRows; }
    public void setUpdatedRows(int updatedRows) { this.updatedRows = updatedRows; }
    public int getSkippedRows() { return skippedRows; }
    public void setSkippedRows(int skippedRows) { this.skippedRows = skippedRows; }
    public int getRemovedRows() { return removedRows; }
    public void setRemovedRows(int removedRows) { this.removedRows = removedRows; }
    public String getErrorSummary() { return errorSummary; }
    public void setErrorSummary(String errorSummary) { this.errorSummary = errorSummary; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public Long getUploadedBy() { return uploadedBy; }
    public void setUploadedBy(Long uploadedBy) { this.uploadedBy = uploadedBy; }
    public String getUploadedByName() { return uploadedByName; }
    public void setUploadedByName(String uploadedByName) { this.uploadedByName = uploadedByName; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getConfirmedAt() { return confirmedAt; }
    public void setConfirmedAt(Instant confirmedAt) { this.confirmedAt = confirmedAt; }
    public Long getConfirmedBy() { return confirmedBy; }
    public void setConfirmedBy(Long confirmedBy) { this.confirmedBy = confirmedBy; }
    public Instant getRolledBackAt() { return rolledBackAt; }
    public void setRolledBackAt(Instant rolledBackAt) { this.rolledBackAt = rolledBackAt; }
    public Long getRolledBackBy() { return rolledBackBy; }
    public void setRolledBackBy(Long rolledBackBy) { this.rolledBackBy = rolledBackBy; }
    public String getRolledBackByName() { return rolledBackByName; }
    public void setRolledBackByName(String rolledBackByName) { this.rolledBackByName = rolledBackByName; }
    public String getRollbackReason() { return rollbackReason; }
    public void setRollbackReason(String rollbackReason) { this.rollbackReason = rollbackReason; }
    public int getRolledBackCreatedRows() { return rolledBackCreatedRows; }
    public void setRolledBackCreatedRows(int rolledBackCreatedRows) { this.rolledBackCreatedRows = rolledBackCreatedRows; }
    public int getRolledBackUpdatedRows() { return rolledBackUpdatedRows; }
    public void setRolledBackUpdatedRows(int rolledBackUpdatedRows) { this.rolledBackUpdatedRows = rolledBackUpdatedRows; }
    public int getRolledBackRemovedRows() { return rolledBackRemovedRows; }
    public void setRolledBackRemovedRows(int rolledBackRemovedRows) { this.rolledBackRemovedRows = rolledBackRemovedRows; }
}
