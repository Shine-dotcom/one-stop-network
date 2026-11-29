package com.example.one_stop_network.evaluation.calculation;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/** 复议/审核变更局部重算的分数对照记录，保证公示期可追溯。 */
@Entity
@Table(name="evaluation_score_revision", indexes=@Index(name="idx_score_rev_scope_student",columnList="scopeKey,studentId"))
public class ScoreRevision {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @Column(nullable=false,length=180) public String scopeKey;
    @Column(nullable=false) public Long studentId;
    public String generation;
    @Column(nullable=false,precision=24,scale=4) public BigDecimal beforeTotal;
    @Column(nullable=false,precision=24,scale=4) public BigDecimal afterTotal;
    /** 各分项 before/after 明细。 */
    @Column(length=2000) public String detail;
    public Long reviewerId;
    @Column(nullable=false) public Instant createdAt=Instant.now();
    public ScoreRevision() { }
}
