package com.example.one_stop_network.evaluation.roster;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * 学生角色档案：与 {@link com.example.one_stop_network.evaluation.domain.EvaluationStudent} 一一对应。
 *
 * <p>名单导入时自动创建（默认普通学生），之后只能由辅导员（管理员）或超管调整等级，
 * 每次调整都写入审计日志的用户角色对象，账号 authorities 同步变更。</p>
 */
@Entity
@Table(name = "student_role",
        uniqueConstraints = @UniqueConstraint(name = "uk_student_role_student", columnNames = "student_id"))
public class StudentRole {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "student_id", nullable = false)
    private Long studentId;

    @Column(nullable = false, length = 64)
    private String studentNumber;

    @Column(nullable = false, length = 32)
    private String roleCode;

    @Column(nullable = false)
    private int roleLevel;

    @Column(nullable = false, length = 255)
    private String authorities;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(length = 500)
    private String remark;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private Instant updatedAt;
    private Long updatedBy;
    @Column(length = 64)
    private String updatedByName;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    public Long getId() { return id; }
    public Long getStudentId() { return studentId; }
    public void setStudentId(Long studentId) { this.studentId = studentId; }
    public String getStudentNumber() { return studentNumber; }
    public void setStudentNumber(String studentNumber) { this.studentNumber = studentNumber; }
    public String getRoleCode() { return roleCode; }
    public void setRoleCode(String roleCode) { this.roleCode = roleCode; }
    public int getRoleLevel() { return roleLevel; }
    public void setRoleLevel(int roleLevel) { this.roleLevel = roleLevel; }
    public String getAuthorities() { return authorities; }
    public void setAuthorities(String authorities) { this.authorities = authorities; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public Long getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(Long updatedBy) { this.updatedBy = updatedBy; }
    public String getUpdatedByName() { return updatedByName; }
    public void setUpdatedByName(String updatedByName) { this.updatedByName = updatedByName; }
}
