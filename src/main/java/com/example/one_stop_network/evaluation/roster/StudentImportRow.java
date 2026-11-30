package com.example.one_stop_network.evaluation.roster;

import jakarta.persistence.*;

/**
 * 学生导入批次的逐行明细。解析阶段写入，作为“错误明细”长期留存（不提供下载）；
 * 每行保存原始单元格值、校验结论与错误原因，确认后仍可追溯当时提交的内容。
 */
@Entity
@Table(name = "student_import_row", indexes = {
        @Index(name = "idx_student_import_row_batch", columnList = "batch_id")
})
public class StudentImportRow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_id", nullable = false)
    private Long batchId;

    /** Excel 中的实际行号（含表头行），便于对照原文件排查。 */
    @Column(nullable = false)
    private int rowNumber;

    @Column(length = 32)
    private String studentNumber;
    @Column(length = 64)
    private String studentName;
    @Column(length = 8)
    private String gender;
    @Column(length = 128)
    private String college;
    @Column(length = 128)
    private String major;
    @Column(length = 128)
    private String className;
    @Column(length = 8)
    private String enrollmentYear;
    @Column(length = 32)
    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private RowAction action = RowAction.ERROR;

    @Column(length = 500)
    private String error;

    /** 命中的既有学生档案（学号已存在时）。 */
    private Long matchedStudentId;
    private Long matchedUserId;

    /* ---- 导入前档案快照：撤销导入时用于把被覆盖的字段还原（仅 UPDATE 行有值） ---- */
    private String oldStudentName;
    @Column(length = 128)
    private String oldCollege;
    @Column(length = 128)
    private String oldMajor;
    @Column(length = 8)
    private String oldGender;
    private Integer oldEnrollmentYear;
    @Column(length = 32)
    private String oldPhone;
    @Column(length = 128)
    private String oldClassName;

    public Long getId() { return id; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long batchId) { this.batchId = batchId; }
    public int getRowNumber() { return rowNumber; }
    public void setRowNumber(int rowNumber) { this.rowNumber = rowNumber; }
    public String getStudentNumber() { return studentNumber; }
    public void setStudentNumber(String studentNumber) { this.studentNumber = studentNumber; }
    public String getStudentName() { return studentName; }
    public void setStudentName(String studentName) { this.studentName = studentName; }
    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }
    public String getCollege() { return college; }
    public void setCollege(String college) { this.college = college; }
    public String getMajor() { return major; }
    public void setMajor(String major) { this.major = major; }
    public String getClassName() { return className; }
    public void setClassName(String className) { this.className = className; }
    public String getEnrollmentYear() { return enrollmentYear; }
    public void setEnrollmentYear(String enrollmentYear) { this.enrollmentYear = enrollmentYear; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public RowAction getAction() { return action; }
    public void setAction(RowAction action) { this.action = action; }
    public String getError() { return error; }
    public void setError(String error) { this.error = error; }
    public Long getMatchedStudentId() { return matchedStudentId; }
    public void setMatchedStudentId(Long matchedStudentId) { this.matchedStudentId = matchedStudentId; }
    public Long getMatchedUserId() { return matchedUserId; }
    public void setMatchedUserId(Long matchedUserId) { this.matchedUserId = matchedUserId; }
    public String getOldStudentName() { return oldStudentName; }
    public void setOldStudentName(String oldStudentName) { this.oldStudentName = oldStudentName; }
    public String getOldCollege() { return oldCollege; }
    public void setOldCollege(String oldCollege) { this.oldCollege = oldCollege; }
    public String getOldMajor() { return oldMajor; }
    public void setOldMajor(String oldMajor) { this.oldMajor = oldMajor; }
    public String getOldGender() { return oldGender; }
    public void setOldGender(String oldGender) { this.oldGender = oldGender; }
    public Integer getOldEnrollmentYear() { return oldEnrollmentYear; }
    public void setOldEnrollmentYear(Integer oldEnrollmentYear) { this.oldEnrollmentYear = oldEnrollmentYear; }
    public String getOldPhone() { return oldPhone; }
    public void setOldPhone(String oldPhone) { this.oldPhone = oldPhone; }
    public String getOldClassName() { return oldClassName; }
    public void setOldClassName(String oldClassName) { this.oldClassName = oldClassName; }
}
