package com.example.one_stop_network.evaluation.calculation;

import com.example.one_stop_network.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 计算任务编排：SQL任务表 + RabbitMQ投递 + 线程池执行。
 * 状态机：QUEUED(待排队)->RUNNING(执行中)->SUCCESS/FAILED；BLOCKED 为完整性校验阻断；锁冲突回到 QUEUED 排队且不计失败。
 */
@Service
public class CalculationTaskService {
    private static final Logger log=LoggerFactory.getLogger(CalculationTaskService.class);
    /** RUNNING 超过该时长视为宕机残留，由扫描器恢复重排。 */
    private static final Duration STALE_RUNNING=Duration.ofMinutes(30);
    private final CalculationTaskRepository tasks;
    private final CalculationService service;
    private final SubmissionCalculationSource source;
    private final RabbitTemplate rabbit;
    private final ThreadPoolTaskExecutor executor;
    private final TransactionTemplate claimTx;
    private final long maxAttempts, retryBaseDelayMs, requeueDelayMs;
    private final String pendingPolicy;

    public CalculationTaskService(CalculationTaskRepository tasks, CalculationService service, SubmissionCalculationSource source,
                                  RabbitTemplate rabbit, @Qualifier("calculationExecutor") ThreadPoolTaskExecutor executor,
                                  PlatformTransactionManager manager,
                                  @Value("${evaluation.calculation.max-attempts:3}") long maxAttempts,
                                  @Value("${evaluation.calculation.retry-base-delay-ms:30000}") long retryBaseDelayMs,
                                  @Value("${evaluation.calculation.dispatch-scan-ms:20000}") long dispatchScanMs,
                                  @Value("${evaluation.calculation.pending-policy:continue}") String pendingPolicy) {
        this.tasks=tasks;this.service=service;this.source=source;this.rabbit=rabbit;this.executor=executor;
        this.claimTx=new TransactionTemplate(manager);
        this.maxAttempts=Math.max(1,maxAttempts);
        this.retryBaseDelayMs=Math.max(1000,retryBaseDelayMs);
        this.requeueDelayMs=Math.max(1000,dispatchScanMs*2);
        this.pendingPolicy=pendingPolicy;
    }

    /** 供控制器等包内组件复用的数据源访问器。 */
    SubmissionCalculationSource source() { return source; }

    /** 入队。非手动任务对同 scope+type+students 去重，避免事件风暴。 */
    public CalculationTask enqueue(CalculationSource.Scope scope, CalculationTask.Type type, Set<Long> studentIds,
                                   CalculationTask.Granularity granularity, String reason, Long actorId, Instant scheduledAt, boolean manual) {
        source.requireWritable(scope);
        String ids=serialize(studentIds);
        if(!manual) {
            Optional<CalculationTask> duplicate=tasks.findByScopeKeyAndStatusOrderByCreatedAtDescIdAsc(CalculationRedis.scopeKey(scope),CalculationTask.Status.QUEUED).stream()
                    .filter(t->t.type==type && Objects.equals(t.studentIds,ids)).findFirst();
            if(duplicate.isPresent()) return duplicate.get();
        }
        CalculationTask t=new CalculationTask();
        t.scopeKey=CalculationRedis.scopeKey(scope);t.academicYear=scope.academicYear();t.classCode=scope.classCode();
        t.type=type;t.granularity=granularity;t.studentIds=ids;t.status=CalculationTask.Status.QUEUED;t.attempt=0;
        t.scheduledAt=scheduledAt==null?Instant.now():scheduledAt;t.dispatched=false;
        t.reason=reason==null?null:reason.substring(0,Math.min(1900,reason.length()));t.actorId=actorId;
        t=tasks.save(t);
        if(!t.scheduledAt.isAfter(Instant.now())) dispatch(t);
        return t;
    }

    /** 完整性校验阻断：任务直接置 BLOCKED 并通知管理员催办。 */
    public CalculationTask enqueueBlocked(CalculationSource.Scope scope, CalculationTask.Granularity granularity, String reason) {
        CalculationTask t=new CalculationTask();
        t.scopeKey=CalculationRedis.scopeKey(scope);t.academicYear=scope.academicYear();t.classCode=scope.classCode();
        t.type=CalculationTask.Type.FULL;t.granularity=granularity;t.studentIds=null;
        t.status=CalculationTask.Status.BLOCKED;t.attempt=0;t.scheduledAt=Instant.now();t.dispatched=false;
        t.reason=reason;t=tasks.save(t);
        service.audit("BLOCKED",scope,null,0,reason,true,null);
        return t;
    }

    /** 手动重试：失败任务重置次数；阻断任务须先通过完整性校验。 */
    public CalculationTask retry(Long id) {
        CalculationTask t=tasks.findById(id).orElseThrow(()->BizException.notFound("计算任务"));
        if(t.status!=CalculationTask.Status.FAILED && t.status!=CalculationTask.Status.BLOCKED)
            throw BizException.badRequest("仅失败或被阻断的任务可重试");
        if(t.status==CalculationTask.Status.BLOCKED) {
            long pending=source.pendingCount(new CalculationSource.Scope(t.academicYear,t.classCode));
            if(pending>0 && !"continue".equals(pendingPolicy))
                throw BizException.badRequest("仍有 "+pending+" 条待审/退回记录，请先催办审核或调整 pending-policy");
        }
        t.status=CalculationTask.Status.QUEUED;t.attempt=0;t.dispatched=false;
        t.scheduledAt=Instant.now();t.updatedAt=Instant.now();
        t=tasks.save(t);dispatch(t);
        return t;
    }

    /** 到期未投递任务的兜底投递 + RUNNING 残留恢复（宕机自愈）。 */
    @Scheduled(fixedDelayString="${evaluation.calculation.dispatch-scan-ms:20000}")
    public void dispatchDue() {
        for(CalculationTask t:tasks.findByStatusAndDispatchedFalseAndScheduledAtLessThanEqualOrderByScheduledAtAscIdAsc(CalculationTask.Status.QUEUED,Instant.now()))
            dispatch(t);
        for(CalculationTask t:tasks.findByStatusAndUpdatedAtLessThanOrderByUpdatedAtAscIdAsc(CalculationTask.Status.RUNNING,Instant.now().minus(STALE_RUNNING))) {
            log.warn("恢复疑似宕机残留的计算任务 {}",t.id);
            claimTx.executeWithoutResult(status->{
                CalculationTask stale=tasks.findById(t.id).orElse(null);
                if(stale==null || stale.status!=CalculationTask.Status.RUNNING) return;
                stale.status=CalculationTask.Status.QUEUED;stale.dispatched=false;stale.scheduledAt=Instant.now();stale.updatedAt=Instant.now();
                tasks.save(stale);
            });
        }
    }

    @RabbitListener(queues="${evaluation.calculation.queue:evaluation-calculation-tasks}")
    public void onMessage(String message) {
        long id;
        try { id=Long.parseLong(message.trim()); }
        catch(RuntimeException ex) { log.warn("无法解析计算任务消息: {}",message); return; }
        try { executor.execute(()->handle(id)); }
        catch(RuntimeException ex) {
            // 线程池饱和：回退 dispatched 标记，扫描器稍后重新投递。
            log.warn("计算线程池饱和，任务 {} 稍后重投",id);
            tasks.findById(id).ifPresent(t->{
                if(t.status==CalculationTask.Status.QUEUED) { t.dispatched=false;t.updatedAt=Instant.now();tasks.save(t); }
            });
        }
    }

    void handle(long id) {
        if(!claim(id)) return;
        CalculationTask t=tasks.findById(id).orElse(null);
        if(t==null) return;
        CalculationSource.Scope scope=new CalculationSource.Scope(t.academicYear,t.classCode);
        try {
            Set<Long> students=parse(t.studentIds);
            if(students==null || !students.isEmpty()) service.recalculate(scope,students,t.type);
            complete(id,CalculationTask.Status.SUCCESS,t.attempt,null);
        } catch(CalculationRedis.LockBusyException ex) {
            // 锁被同班任务占用：排队等待，不计失败次数。
            requeue(id,Instant.now().plusMillis(requeueDelayMs),0,null);
        } catch(RuntimeException ex) {
            int attempt=t.attempt+1;
            if(attempt>=maxAttempts) {
                complete(id,CalculationTask.Status.FAILED,attempt,"attempt="+attempt+" "+ex.getClass().getSimpleName()+": "+Objects.toString(ex.getMessage(),""));
                service.audit("FAILED",scope,null,attempt,ex.getClass().getSimpleName()+": "+Objects.toString(ex.getMessage(),""),true,null);
            } else {
                // 指数退避：base*2^(attempt-1)。
                requeue(id,Instant.now().plusMillis(retryBaseDelayMs*(1L<<(attempt-1))),attempt,"retry scheduled");
            }
        }
    }

    private boolean claim(long id) {
        Boolean ok=claimTx.execute(status->{
            CalculationTask t=tasks.findById(id).orElse(null);
            if(t==null || t.status!=CalculationTask.Status.QUEUED) return false;
            t.status=CalculationTask.Status.RUNNING;t.updatedAt=Instant.now();
            tasks.save(t);return true;
        });
        return Boolean.TRUE.equals(ok);
    }
    private void complete(long id,CalculationTask.Status status,int attempt,String note) {
        claimTx.executeWithoutResult(tx->{
            CalculationTask t=tasks.findById(id).orElse(null);
            if(t==null || t.status!=CalculationTask.Status.RUNNING) return;
            t.status=status;t.attempt=attempt;t.updatedAt=Instant.now();
            if(note!=null) t.reason=(t.reason==null?"":t.reason+" | ")+note;
            tasks.save(t);
        });
    }
    private void requeue(long id,Instant scheduledAt,int attempt,String note) {
        claimTx.executeWithoutResult(tx->{
            CalculationTask t=tasks.findById(id).orElse(null);
            if(t==null || t.status!=CalculationTask.Status.RUNNING) return;
            t.status=CalculationTask.Status.QUEUED;t.dispatched=false;t.scheduledAt=scheduledAt;
            if(attempt>0) t.attempt=attempt;
            t.updatedAt=Instant.now();
            if(note!=null) t.reason=(t.reason==null?"":t.reason+" | ")+note;
            tasks.save(t);
        });
    }
    private void dispatch(CalculationTask t) {
        try { rabbit.convertAndSend(CalculationQueue.EXCHANGE_NAME,CalculationQueue.ROUTING_KEY,Long.toString(t.id)); }
        catch(RuntimeException ex) {
            // RabbitMQ 不可达：保持 dispatched=false，扫描器稍后重投。
            log.warn("任务 {} 投递失败，等待扫描器重试",t.id);
            return;
        }
        t.dispatched=true;t.updatedAt=Instant.now();
        tasks.save(t);
    }
    static String serialize(Set<Long> studentIds) {
        return studentIds==null?null:studentIds.stream().sorted().map(String::valueOf).collect(Collectors.joining(","));
    }
    static Set<Long> parse(String value) {
        if(value==null || value.isBlank()) return null;
        return Arrays.stream(value.split(",")).map(s->Long.valueOf(s.trim())).collect(Collectors.toCollection(java.util.LinkedHashSet::new));
    }
}
