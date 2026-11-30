package com.example.one_stop_network.evaluation.roster;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * 学生名册组织字典项：学院 - 专业 - 班级 三元组。
 *
 * <p>导入学生名单时，学院、专业、班级必须在本字典中存在，否则该行按
 * “班级不存在/专业不存在”整行标记错误。字典由管理员维护，不允许通过导入
 * 文件自动创建新的班级，避免拼写差异产生重复班级。</p>
 */
@Entity
@Table(name = "student_org_unit",
        uniqueConstraints = @UniqueConstraint(name = "uk_student_org_unit_triple",
                columnNames = {"college", "major", "class_name"}))
public class StudentOrgUnit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 128)
    private String college;

    @Column(nullable = false, length = 128)
    private String major;

    @Column(name = "class_name", nullable = false, length = 128)
    private String className;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(length = 64)
    private String createdBy;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getCollege() { return college; }
    public void setCollege(String college) { this.college = college; }
    public String getMajor() { return major; }
    public void setMajor(String major) { this.major = major; }
    public String getClassName() { return className; }
    public void setClassName(String className) { this.className = className; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public Instant getCreatedAt() { return createdAt; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
}
