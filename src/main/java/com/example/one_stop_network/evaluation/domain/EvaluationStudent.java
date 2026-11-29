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
    private boolean graduatedFrozen;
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
}
