package com.example.one_stop_network.evaluation.roster;

import jakarta.persistence.*;

/** 教师导入批次逐行明细：原始单元格值、处理结论与错误原因，长期留存供查看。 */
@Entity
@Table(name = "teacher_import_row", indexes = {
        @Index(name = "idx_teacher_import_row_batch", columnList = "batch_id")
})
public class TeacherImportRow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_id", nullable = false)
    private Long batchId;

    @Column(nullable = false)
    private int rowNumber;

    @Column(length = 32)
    private String employeeNo;
    @Column(length = 64)
    private String name;
    @Column(length = 8)
    private String gender;
    @Column(length = 128)
    private String college;
    @Column(length = 64)
    private String title;
    @Column(length = 64)
    private String position;
    @Column(length = 32)
    private String phone;
    @Column(length = 128)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private RowAction action = RowAction.ERROR;

    @Column(length = 500)
    private String error;

    private Long matchedTeacherId;
    private Long matchedUserId;

    /* ---- 导入前档案快照：撤销导入时用于把被覆盖的字段还原（仅 UPDATE 行有值） ---- */
    @Column(length = 64)
    private String oldName;
    @Column(length = 8)
    private String oldGender;
    @Column(length = 128)
    private String oldCollege;
    @Column(length = 64)
    private String oldTitle;
    @Column(length = 64)
    private String oldPosition;
    @Column(length = 32)
    private String oldPhone;
    @Column(length = 128)
    private String oldEmail;

    public Long getId() { return id; }
    public Long getBatchId() { return batchId; }
    public void setBatchId(Long batchId) { this.batchId = batchId; }
    public int getRowNumber() { return rowNumber; }
    public void setRowNumber(int rowNumber) { this.rowNumber = rowNumber; }
    public String getEmployeeNo() { return employeeNo; }
    public void setEmployeeNo(String employeeNo) { this.employeeNo = employeeNo; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }
    public String getCollege() { return college; }
    public void setCollege(String college) { this.college = college; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getPosition() { return position; }
    public void setPosition(String position) { this.position = position; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public RowAction getAction() { return action; }
    public void setAction(RowAction action) { this.action = action; }
    public String getError() { return error; }
    public void setError(String error) { this.error = error; }
    public Long getMatchedTeacherId() { return matchedTeacherId; }
    public void setMatchedTeacherId(Long matchedTeacherId) { this.matchedTeacherId = matchedTeacherId; }
    public Long getMatchedUserId() { return matchedUserId; }
    public void setMatchedUserId(Long matchedUserId) { this.matchedUserId = matchedUserId; }
    public String getOldName() { return oldName; }
    public void setOldName(String oldName) { this.oldName = oldName; }
    public String getOldGender() { return oldGender; }
    public void setOldGender(String oldGender) { this.oldGender = oldGender; }
    public String getOldCollege() { return oldCollege; }
    public void setOldCollege(String oldCollege) { this.oldCollege = oldCollege; }
    public String getOldTitle() { return oldTitle; }
    public void setOldTitle(String oldTitle) { this.oldTitle = oldTitle; }
    public String getOldPosition() { return oldPosition; }
    public void setOldPosition(String oldPosition) { this.oldPosition = oldPosition; }
    public String getOldPhone() { return oldPhone; }
    public void setOldPhone(String oldPhone) { this.oldPhone = oldPhone; }
    public String getOldEmail() { return oldEmail; }
    public void setOldEmail(String oldEmail) { this.oldEmail = oldEmail; }
}
