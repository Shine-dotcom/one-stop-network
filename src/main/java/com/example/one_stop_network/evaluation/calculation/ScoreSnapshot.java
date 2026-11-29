package com.example.one_stop_network.evaluation.calculation;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
@Entity
@Table(name="evaluation_score_snapshot", uniqueConstraints=@UniqueConstraint(columnNames={"generation","studentId"}))
public class ScoreSnapshot {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(nullable=false) public String generation;
 @Column(nullable=false) public String academicYear;
 @Column(nullable=false) public String classCode;
 @Column(nullable=false) public Long studentId;
 @Column(nullable=false) public String studentNumber;
 @Column(nullable=false,precision=24,scale=8) public BigDecimal moral;
 @Column(nullable=false,precision=24,scale=8) public BigDecimal academic;
 @Column(nullable=false,precision=24,scale=8) public BigDecimal physical;
 @Column(nullable=false,precision=24,scale=8) public BigDecimal aesthetic;
 @Column(nullable=false,precision=24,scale=8) public BigDecimal labor;
 @Column(nullable=false,precision=24,scale=4) public BigDecimal total;
 @Column(nullable=false) public int classRank;
 /** Boolean 允许旧数据行为 null；null 视为参评。冻结/毕业学生为 false，分数清零、名次为0、不进排名缓存。 */
 public Boolean participating;
 @Column(nullable=false) public Instant calculatedAt;
 public ScoreSnapshot() { }
 public boolean isParticipating() { return participating==null || participating; }
 public ScoreSnapshot copy(String next) {
  ScoreSnapshot s=new ScoreSnapshot(); s.generation=next; s.academicYear=academicYear; s.classCode=classCode; s.studentId=studentId;s.studentNumber=studentNumber;
  s.moral=moral;s.academic=academic;s.physical=physical;s.aesthetic=aesthetic;s.labor=labor;s.total=total;s.classRank=classRank;s.participating=participating;s.calculatedAt=calculatedAt;return s;
 }
}
