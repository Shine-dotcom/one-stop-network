package com.example.one_stop_network.evaluation.audit;

/**
 * 审计日志写入参数。使用链式 setter 组装，避免在业务代码中出现超长构造参数。
 */
public final class AuditEntry {
    private final AuditOperation operation;
    private AuditObjectType objectType;
    private Long objectId;
    private Long submissionId;
    private Long studentId;
    private Long periodId;
    private String academicYear;
    private String beforeSnapshot;
    private String afterSnapshot;
    private String changes;
    private String reason;
    private String remark;
    private boolean system;

    private AuditEntry(AuditOperation operation) {
        if (operation == null) throw new IllegalArgumentException("审计操作类型不能为空");
        this.operation = operation;
        this.objectType = operation.getObjectType();
    }

    public static AuditEntry of(AuditOperation operation) {
        return new AuditEntry(operation);
    }

    public AuditEntry object(AuditObjectType type, Long id) {
        this.objectType = type;
        this.objectId = id;
        return this;
    }

    public AuditEntry objectId(Long id) {
        this.objectId = id;
        return this;
    }

    public AuditEntry submission(Long id) {
        this.submissionId = id;
        return this;
    }

    public AuditEntry student(Long id) {
        this.studentId = id;
        return this;
    }

    public AuditEntry period(Long id) {
        this.periodId = id;
        return this;
    }

    public AuditEntry academicYear(String academicYear) {
        this.academicYear = academicYear;
        return this;
    }

    public AuditEntry before(String beforeSnapshot) {
        this.beforeSnapshot = beforeSnapshot;
        return this;
    }

    public AuditEntry after(String afterSnapshot) {
        this.afterSnapshot = afterSnapshot;
        return this;
    }

    public AuditEntry changes(String changes) {
        this.changes = changes;
        return this;
    }

    public AuditEntry reason(String reason) {
        this.reason = reason;
        return this;
    }

    public AuditEntry remark(String remark) {
        this.remark = remark;
        return this;
    }

    /** 定时任务等无登录上下文的操作，操作人固定记录为“系统任务”。 */
    public AuditEntry system() {
        this.system = true;
        return this;
    }

    public AuditOperation getOperation() { return operation; }
    public AuditObjectType getObjectType() { return objectType; }
    public Long getObjectId() { return objectId; }
    public Long getSubmissionId() { return submissionId; }
    public Long getStudentId() { return studentId; }
    public Long getPeriodId() { return periodId; }
    public String getAcademicYear() { return academicYear; }
    public String getBeforeSnapshot() { return beforeSnapshot; }
    public String getAfterSnapshot() { return afterSnapshot; }
    public String getChanges() { return changes; }
    public String getReason() { return reason; }
    public String getRemark() { return remark; }
    public boolean isSystem() { return system; }
}
