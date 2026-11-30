package com.example.one_stop_network.evaluation.grade.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;

/** 单门课程成绩明细：保留原始文本、解析后的学分/成绩/绩点以及是否纳入统计。 */
@Entity
@Table(name = "evaluation_course_grade", indexes = {
        @Index(name = "idx_eval_course_grade_import", columnList = "importId"),
        @Index(name = "idx_eval_course_grade_student", columnList = "studentNumber")
})
public class EvaluationCourseGrade {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long importId;
    @Column(nullable = false) private int rowNumber;
    @Column(length = 64) private String studentNumber;
    @Column(length = 128) private String studentName;
    @Column(length = 64) private String courseCode;
    @Column(length = 255) private String courseName;
    @Column(precision = 6, scale = 2) private BigDecimal credit;
    @Column(precision = 6, scale = 2) private BigDecimal score;
    @Column(length = 32) private String rawScore;
    @Column(precision = 4, scale = 2) private BigDecimal gradePoint;
    @Column(length = 255) private String note;
    @Column(nullable = false) private boolean included;
    @Column(length = 500) private String error;

    public Long getId() { return id; }
    public Long getImportId() { return importId; }
    public void setImportId(Long importId) { this.importId = importId; }
    public int getRowNumber() { return rowNumber; }
    public void setRowNumber(int rowNumber) { this.rowNumber = rowNumber; }
    public String getStudentNumber() { return studentNumber; }
    public void setStudentNumber(String studentNumber) { this.studentNumber = studentNumber; }
    public String getStudentName() { return studentName; }
    public void setStudentName(String studentName) { this.studentName = studentName; }
    public String getCourseCode() { return courseCode; }
    public void setCourseCode(String courseCode) { this.courseCode = courseCode; }
    public String getCourseName() { return courseName; }
    public void setCourseName(String courseName) { this.courseName = courseName; }
    public BigDecimal getCredit() { return credit; }
    public void setCredit(BigDecimal credit) { this.credit = credit; }
    public BigDecimal getScore() { return score; }
    public void setScore(BigDecimal score) { this.score = score; }
    public String getRawScore() { return rawScore; }
    public void setRawScore(String rawScore) { this.rawScore = rawScore; }
    public BigDecimal getGradePoint() { return gradePoint; }
    public void setGradePoint(BigDecimal gradePoint) { this.gradePoint = gradePoint; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public boolean isIncluded() { return included; }
    public void setIncluded(boolean included) { this.included = included; }
    public String getError() { return error; }
    public void setError(String error) { this.error = error; }
}
