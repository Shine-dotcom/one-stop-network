package com.example.one_stop_network.evaluation.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.math.BigDecimal;

@Entity
@Table(name = "evaluation_period", uniqueConstraints = @UniqueConstraint(name="uk_evaluation_period_scope", columnNames={"academic_year", "class_name"}))
public class EvaluationPeriod {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name="academic_year", nullable=false, length=32)
    private String academicYear;
    @Column(name="class_name", nullable=false, length=128)
    private String className;
    private Instant openAt;
    private Instant closeAt;
    private boolean enabled;
    private boolean archived;
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getAcademicYear() { return academicYear; }
    public void setAcademicYear(String academicYear) { this.academicYear = academicYear; }
    public String getClassName() { return className; }
    public void setClassName(String className) { this.className = className; }
    public Instant getOpenAt() { return openAt; }
    public void setOpenAt(Instant openAt) { this.openAt = openAt; }
    public Instant getCloseAt() { return closeAt; }
    public void setCloseAt(Instant closeAt) { this.closeAt = closeAt; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public boolean isArchived() { return archived; }
    public void setArchived(boolean archived) { this.archived = archived; }
}
