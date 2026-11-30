package com.example.one_stop_network.evaluation.grade.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;

/**
 * 按学生聚合后的成绩结果：
 * - weightedAverage：学分加权平均分（政策中“考试课程分”的基数）；
 * - weightedGpa：学分加权平均绩点（默认 5 分制：(成绩-50)/10，低于 60 为 0）；
 * - academicScore：按政策折算的智育课程分 = weightedAverage × 45%。
 */
@Entity
@Table(name = "evaluation_student_grade", indexes = {
        @Index(name = "idx_eval_student_grade_import", columnList = "importId"),
        @Index(name = "idx_eval_student_grade_number", columnList = "studentNumber")
})
public class EvaluationStudentGrade {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long importId;
    /** 匹配到 evaluation_student 时写入；成绩可先于档案导入，因此允许为空。 */
    private Long matchedStudentId;
    @Column(nullable = false, length = 64) private String studentNumber;
    @Column(length = 128) private String studentName;
    @Column(length = 128) private String className;
    private int courseCount;
    @Column(precision = 8, scale = 2) private BigDecimal totalCredits;
    @Column(precision = 8, scale = 4) private BigDecimal weightedAverage;
    @Column(precision = 8, scale = 4) private BigDecimal weightedGpa;
    @Column(precision = 8, scale = 4) private BigDecimal academicScore;

    public Long getId() { return id; }
    public Long getImportId() { return importId; }
    public void setImportId(Long importId) { this.importId = importId; }
    public Long getMatchedStudentId() { return matchedStudentId; }
    public void setMatchedStudentId(Long matchedStudentId) { this.matchedStudentId = matchedStudentId; }
    public String getStudentNumber() { return studentNumber; }
    public void setStudentNumber(String studentNumber) { this.studentNumber = studentNumber; }
    public String getStudentName() { return studentName; }
    public void setStudentName(String studentName) { this.studentName = studentName; }
    public String getClassName() { return className; }
    public void setClassName(String className) { this.className = className; }
    public int getCourseCount() { return courseCount; }
    public void setCourseCount(int courseCount) { this.courseCount = courseCount; }
    public BigDecimal getTotalCredits() { return totalCredits; }
    public void setTotalCredits(BigDecimal totalCredits) { this.totalCredits = totalCredits; }
    public BigDecimal getWeightedAverage() { return weightedAverage; }
    public void setWeightedAverage(BigDecimal weightedAverage) { this.weightedAverage = weightedAverage; }
    public BigDecimal getWeightedGpa() { return weightedGpa; }
    public void setWeightedGpa(BigDecimal weightedGpa) { this.weightedGpa = weightedGpa; }
    public BigDecimal getAcademicScore() { return academicScore; }
    public void setAcademicScore(BigDecimal academicScore) { this.academicScore = academicScore; }
}
