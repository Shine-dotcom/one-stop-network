package com.example.one_stop_network.evaluation.calculation;

import com.example.one_stop_network.evaluation.submission.EvaluationChangedEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.*;
import java.util.*;

/**
 * 触发入口只入队任务，不再同步计算：
 * - PERIOD_CLOSED：关闭后立即全量计算（默认缓冲 0 分钟），入队前做完整性校验（待审/退回残留按策略阻断或继续，
 *   默认继续以保证“一关闭就开始计算”）。
 * - STUDENT_CHANGED：复议/审核变更驱动的学生局部重算（重排名次+对照记录）。
 * - nightly：每日低峰窗口对前一自然日审核变更学生做增量预览（不刷名次）。
 */
@Component
public class CalculationTriggers {
    private static final Logger log=LoggerFactory.getLogger(CalculationTriggers.class);
    private final CalculationTaskService tasks;
    private final SubmissionCalculationSource source;
    private final ZoneId zone;
    private final long closeBufferMinutes;
    private final String pendingPolicy;
    public CalculationTriggers(CalculationTaskService tasks,SubmissionCalculationSource source,
                               @Value("${evaluation.calculation.zone:Asia/Shanghai}") String zone,
                               @Value("${evaluation.calculation.close-buffer-minutes:0}") long closeBufferMinutes,
                               @Value("${evaluation.calculation.pending-policy:continue}") String pendingPolicy) {
        this.tasks=tasks;this.source=source;this.zone=ZoneId.of(zone);
        this.closeBufferMinutes=Math.max(0,closeBufferMinutes);this.pendingPolicy=pendingPolicy;
    }
    @TransactionalEventListener(phase=TransactionPhase.AFTER_COMMIT)
    public void changed(EvaluationChangedEvent event) {
        if(event.kind()==EvaluationChangedEvent.Kind.PERIOD_ARCHIVED || source.archived(event.periodId())) return;
        try {
            CalculationSource.Scope scope=source.scope(event.periodId());
            if(event.kind()==EvaluationChangedEvent.Kind.PERIOD_CLOSED) {
                long pending=source.pendingCount(scope);
                if(pending>0 && !"continue".equals(pendingPolicy)) {
                    tasks.enqueueBlocked(scope,CalculationTask.Granularity.CLASS,
                            "通道关闭完整性校验未通过：待审/退回记录 "+pending+" 条，请催办审核后手动重试任务");
                } else {
                    String closeReason = closeBufferMinutes > 0
                            ? "申报通道关闭全量计算（缓冲" + closeBufferMinutes + "分钟）"
                            : "申报通道关闭立即全量计算";
                    tasks.enqueue(scope,CalculationTask.Type.FULL,null,CalculationTask.Granularity.CLASS,
                            closeReason,null,
                            Instant.now().plus(Duration.ofMinutes(closeBufferMinutes)),false);
                }
            } else {
                tasks.enqueue(scope,CalculationTask.Type.RECONSIDERATION,Set.of(event.studentId()),
                        CalculationTask.Granularity.STUDENT,"审核结果变更局部重算",null,Instant.now(),false);
            }
        } catch(RuntimeException ex) {
            log.error("综测计算任务入队失败; SQL任务日志与管理员通知可查",ex);
        }
    }
    /** Calendar boundaries, not now-minus-24h: midnight never drops yesterday's changes. */
    public static Instant[] previousDay(Instant now,ZoneId zone) {
        LocalDate today=now.atZone(zone).toLocalDate();
        return new Instant[]{today.minusDays(1).atStartOfDay(zone).toInstant(),today.atStartOfDay(zone).toInstant()};
    }
    @Scheduled(cron="${evaluation.calculation.nightly-cron:0 0 2 * * *}",zone="${evaluation.calculation.zone:Asia/Shanghai}")
    public void nightly() {
        Instant[] window=previousDay(Instant.now(),zone);
        Map<CalculationSource.Scope,Set<Long>> groups=new HashMap<>();
        for(CalculationSource.ChangedStudent c:source.changedStudents(window[0],window[1])) groups.computeIfAbsent(c.scope(),s->new HashSet<>()).add(c.studentId());
        groups.forEach((scope,students)->{
            try {
                tasks.enqueue(scope,CalculationTask.Type.INCREMENTAL_PREVIEW,students,CalculationTask.Granularity.STUDENT,
                        "每日增量预览 "+window[0]+"~"+window[1],null,Instant.now(),false);
            } catch(RuntimeException ex) {log.error("Nightly evaluation enqueue failed for {}",scope,ex);}
        });
    }
}
