package com.example.one_stop_network.evaluation.roster;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * 教师档案（师生档案中的教师部分）。
 *
 * <p>与登录账号 app_user 一一对应（账号默认等于工号）。教师档案用于维护工号、姓名、
 * 学院、职称/职务与联系方式，供名册展示、审核分工与通知使用；角色仍由账号 authorities
 * 承担（ROLE_TEACHER / ROLE_ADMIN 等）。</p>
 */
@Entity
@Table(name = "teacher_profile",
        uniqueConstraints = @UniqueConstraint(name = "uk_teacher_profile_user", columnNames = "user_id"))
public class TeacherProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** 工号/教职工号，唯一；导入与手动新增都以它作为判重依据。 */
    @Column(nullable = false, unique = true, length = 32)
    private String employeeNo;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(length = 8)
    private String gender;

    @Column(length = 128)
    private String college;

    /** 职称，如 讲师 / 副教授 / 教授。 */
    @Column(length = 64)
    private String title;

    /** 职务，如 辅导员 / 班主任 / 教研室主任。 */
    @Column(length = 64)
    private String position;

    @Column(length = 32)
    private String phone;

    @Column(length = 128)
    private String email;

    /** 是否在册：全量覆盖导入时未出现在名单中的教师被移出在册（账号停用，档案保留）。 */
    @Column(nullable = false, columnDefinition = "boolean default true")
    private boolean rosterActive = true;

    private Instant rosterRemovedAt;

    private Long importBatchId;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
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
    public boolean isRosterActive() { return rosterActive; }
    public void setRosterActive(boolean rosterActive) { this.rosterActive = rosterActive; }
    public Instant getRosterRemovedAt() { return rosterRemovedAt; }
    public void setRosterRemovedAt(Instant rosterRemovedAt) { this.rosterRemovedAt = rosterRemovedAt; }
    public Long getImportBatchId() { return importBatchId; }
    public void setImportBatchId(Long importBatchId) { this.importBatchId = importBatchId; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
