package com.example.one_stop_network.evaluation.roster;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * 班主任与班级的绑定关系（一对多：一个班主任可带多个班，一个班可有多名班主任）。
 *
 * <p>权限范围以这张表为准：班主任只能操作自己绑定的班级。教师在角色管理里
 * 勾选“班主任”时必须同时选择班级；取消班主任角色时绑定一并清除。</p>
 */
@Entity
@Table(name = "teacher_class_binding",
        uniqueConstraints = @UniqueConstraint(name = "uk_teacher_class_binding",
                columnNames = {"user_id", "class_name"}),
        indexes = @Index(name = "idx_teacher_class_binding_user", columnList = "user_id"))
public class TeacherClassBinding {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 关联登录账号（app_user.id），而不是教师档案 ID：账号被删除时直接按账号清理。 */
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "class_name", nullable = false, length = 128)
    private String className;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getClassName() { return className; }
    public void setClassName(String className) { this.className = className; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
