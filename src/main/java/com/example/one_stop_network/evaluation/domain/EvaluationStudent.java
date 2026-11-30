package com.example.one_stop_network.evaluation.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.math.BigDecimal;

@Entity
@Table(name = "evaluation_student")
public class EvaluationStudent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name="user_id", nullable = false, unique = true)
    private Long userId;
    @com.fasterxml.jackson.annotation.JsonIgnore
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", referencedColumnName = "id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_evaluation_student_user"))
    private com.example.one_stop_network.auth.entity.User linkedUser;
    @Column(nullable = false, unique = true)
    private String studentNumber;
    private String className;
    /** 学院：来自学生名单导入，用于名册归属与统计；手工建档案时代填学校默认学院。 */
    @Column(length = 128)
    private String college;
    /** 专业：必须是学院-专业-班级字典中已存在的项，导入前校验。 */
    @Column(length = 128)
    private String major;
    /** 性别：男 / 女。 */
    @Column(length = 8)
    private String gender;
    /** 入学年份：四位年份，如 2026。 */
    private Integer enrollmentYear;
    /** 联系电话（选填）：导入模板中的第 8 列，仅内部联系使用。 */
    @Column(length = 32)
    private String phone;
    /**
     * 是否在册：全量覆盖导入时，未出现在新名单中的学生被移出名单（保留成绩与历史申报），
     * 账号停用但不删除任何历史数据；增量导入不影响该字段。
     */
    @Column(nullable = false, columnDefinition = "boolean default true")
    private boolean rosterActive = true;
    /** 移出名单的时间；重新出现在名单中时清空。 */
    private Instant rosterRemovedAt;
    /** 最近一次导入批次，便于从档案追溯名单来源。 */
    private Long importBatchId;
    /** 毕业冻结：账号申报资格被冻结，登录与提交双重校验；冻结前在途申报照常审核。 */
    private boolean graduatedFrozen;
    /** 本次冻结生效时间；解冻后清空，历史变更保留在审计日志中。 */
    private Instant frozenAt;
    @Column(length = 500)
    private String frozenReason;
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getStudentNumber() { return studentNumber; }
    public void setStudentNumber(String studentNumber) { this.studentNumber = studentNumber; }
    public String getClassName() { return className; }
    public void setClassName(String className) { this.className = className; }
    public String getCollege() { return college; }
    public void setCollege(String college) { this.college = college; }
    public String getMajor() { return major; }
    public void setMajor(String major) { this.major = major; }
    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }
    public Integer getEnrollmentYear() { return enrollmentYear; }
    public void setEnrollmentYear(Integer enrollmentYear) { this.enrollmentYear = enrollmentYear; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public boolean isRosterActive() { return rosterActive; }
    public void setRosterActive(boolean rosterActive) { this.rosterActive = rosterActive; }
    public Instant getRosterRemovedAt() { return rosterRemovedAt; }
    public void setRosterRemovedAt(Instant rosterRemovedAt) { this.rosterRemovedAt = rosterRemovedAt; }
    public Long getImportBatchId() { return importBatchId; }
    public void setImportBatchId(Long importBatchId) { this.importBatchId = importBatchId; }
    public boolean isGraduatedFrozen() { return graduatedFrozen; }
    public void setGraduatedFrozen(boolean graduatedFrozen) { this.graduatedFrozen = graduatedFrozen; }
    public Instant getFrozenAt() { return frozenAt; }
    public void setFrozenAt(Instant frozenAt) { this.frozenAt = frozenAt; }
    public String getFrozenReason() { return frozenReason; }
    public void setFrozenReason(String frozenReason) { this.frozenReason = frozenReason; }
    /** 账号状态：冻结即“已冻结”，否则“正常”。供登录响应与前端按钮禁用使用。 */
    @Transient
    public String getAccountStatus() { return graduatedFrozen ? "FROZEN" : "ACTIVE"; }
}
