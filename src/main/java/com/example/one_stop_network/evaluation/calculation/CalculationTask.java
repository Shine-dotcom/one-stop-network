package com.example.one_stop_network.evaluation.calculation;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * 持久化计算任务：入队、执行、重试、阻断全部留痕，宕机后可由扫描器恢复。
 * type 同时是计算模式：FULL 全量重排名次；INCREMENTAL_PREVIEW 只更新本人分数且名次保持旧值；
 * RECONSIDERATION 复议局部重算并重排名次、写对照记录。
 */
@Entity
@Table(name="evaluation_calculation_task", indexes={
        @Index(name="idx_calc_task_scope",columnList="scopeKey"),
        @Index(name="idx_calc_task_status_sched",columnList="status,scheduledAt"),
        @Index(name="idx_calc_task_year_class",columnList="academicYear,classCode")})
public class CalculationTask {
    public enum Type { FULL, INCREMENTAL_PREVIEW, RECONSIDERATION }
    public enum Granularity { YEAR, CLASS, STUDENT }
    public enum Status { QUEUED, RUNNING, SUCCESS, FAILED, BLOCKED }

    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @Column(nullable=false,length=180) public String scopeKey;
    @Column(nullable=false) public String academicYear;
    @Column(nullable=false) public String classCode;
    @Column(nullable=false) @Enumerated(EnumType.STRING) public Type type;
    @Column(nullable=false) @Enumerated(EnumType.STRING) public Granularity granularity;
    /** 目标学生ID逗号分隔；null 表示全班/全量。 */
    @Column(length=4000) public String studentIds;
    @Column(nullable=false) @Enumerated(EnumType.STRING) public Status status;
    public int attempt;
    @Column(nullable=false) public Instant scheduledAt;
    /** 消息是否已投递 RabbitMQ；投递失败由扫描器重试。 */
    @Column(nullable=false) public boolean dispatched;
    @Column(length=2000) public String reason;
    public Long actorId;
    @Column(nullable=false) public Instant createdAt=Instant.now();
    @Column(nullable=false) public Instant updatedAt=Instant.now();
    public CalculationTask() { }
}
