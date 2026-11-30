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
