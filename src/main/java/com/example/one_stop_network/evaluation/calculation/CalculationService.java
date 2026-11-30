package com.example.one_stop_network.evaluation.calculation;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;
import static com.example.one_stop_network.evaluation.calculation.CalculationSource.*;

@Service
public class CalculationService {
    private final CalculationSource source;
    private final CalculationRedis redis;
    private final ScoreSnapshotRepository scores;
    private final CalculationHeadRepository heads;
    private final CalculationLogRepository logs;
    private final ScoreRevisionRepository revisions;
    private final ScoreReadyNotifier scoreReadyNotifier;
    private final TransactionTemplate transaction, independent;
    public CalculationService(CalculationSource source, CalculationRedis redis, ScoreSnapshotRepository scores,
                              CalculationHeadRepository heads, CalculationLogRepository logs, ScoreRevisionRepository revisions,
                              ScoreReadyNotifier scoreReadyNotifier, PlatformTransactionManager manager) {
        this.source=source;this.redis=redis;this.scores=scores;this.heads=heads;this.logs=logs;this.revisions=revisions;
        this.scoreReadyNotifier=scoreReadyNotifier;
        transaction=new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        independent=new TransactionTemplate(manager);independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    /**
     * 单次执行，不做内部重试：失败重试、指数退避与锁冲突排队由任务队列（CalculationTaskService）负责。
     * students==null 为全量；非空为局部（INCREMENTAL_PREVIEW 保持旧名次，RECONSIDERATION 重排名并写对照）。
     */
    public String recalculate(Scope scope, Set<Long> students, CalculationTask.Type type) {
        if(scope.academicYear()==null || scope.classCode()==null) throw new IllegalArgumentException("Year and class required");
        if(students!=null && students.isEmpty()) throw new IllegalArgumentException("Partial calculation needs at least one student");
        source.requireWritable(scope);
        String generation=UUID.randomUUID().toString();
        redis.state(generation,"PENDING",0,0);
        audit("STARTED",scope,generation,1,null,false,null);
        try(CalculationRedis.Lease lease=redis.acquire(scope)) {
            List<ScoreSnapshot> result=transaction.execute(status->rebuild(scope,students,generation,lease,type));
            redis.cache(generation,Objects.requireNonNull(result));
            return generation;
        }
    }
    private List<ScoreSnapshot> rebuild(Scope scope,Set<Long> selected,String generation,CalculationRedis.Lease lease,CalculationTask.Type type) {
        lease.check();
        source.lockWritable(scope);
        CalculationHead head=heads.findById(CalculationRedis.scopeKey(scope)).orElseGet(()->new CalculationHead(CalculationRedis.scopeKey(scope)));
        Map<Long,ScoreSnapshot> previous=new HashMap<>();
        if(head.generation!=null) for(ScoreSnapshot old:scores.findByGenerationOrderByClassRankAscStudentIdAsc(head.generation)) previous.put(old.studentId,old);
        Map<Long,ScoreSnapshot> next=new HashMap<>();
        for(ScoreSnapshot old:previous.values()) {
            ScoreSnapshot copy=old.copy(generation);
            if(!copy.isParticipating()) copy.classRank=0;
            next.put(copy.studentId,copy);
        }
        List<Student> roster=source.students(scope);
        Set<Long> rosterIds=new HashSet<>();
        for(Student student:roster) rosterIds.add(student.studentId());
        // 智育考试课程分来自本学年/班级已确认的成绩导入；没有批次时为空，按 0 计算。
        Map<Long,BigDecimal> courseScores=source.courseScores(scope);
        redis.state(generation,"RUNNING",0,roster.size());
        int completed=0;
        for(Student student:roster) {
            lease.check();
            ScoreSnapshot s;
            if(student.graduatedFrozen()) {
                // 毕业冻结学生：条目保留并标注不参评，分数清零、名次0，不参与排名。
                s=frozen(scope,generation,student);
            } else if(selected!=null && !selected.contains(student.studentId())) {
                completed++;redis.state(generation,"RUNNING",completed,roster.size());continue;
            } else {
                BigDecimal courseScore=courseScores.getOrDefault(student.studentId(),BigDecimal.ZERO);
                ScoreAlgorithm.Score score=ScoreAlgorithm.calculate(source.approvedRecords(scope,student.studentId()),courseScore);
                s=new ScoreSnapshot();
                s.generation=generation;s.academicYear=scope.academicYear();s.classCode=scope.classCode();s.studentId=student.studentId();s.studentNumber=student.studentNumber();
                s.moral=score.items().get(Category.MORAL);s.academic=score.items().get(Category.ACADEMIC);s.physical=score.items().get(Category.PHYSICAL);
                s.aesthetic=score.items().get(Category.AESTHETIC);s.labor=score.items().get(Category.LABOR);s.total=score.total();
                s.participating=true;s.calculatedAt=Instant.now();
                if(type==CalculationTask.Type.INCREMENTAL_PREVIEW) {
                    ScoreSnapshot old=previous.get(student.studentId());
                    s.classRank=old!=null && old.isParticipating() ? old.classRank : 0;
                }
                redis.records(generation,s.studentId,score.recordIds());
                if(type==CalculationTask.Type.RECONSIDERATION) writeRevision(scope,student,previous.get(student.studentId()),s);
            }
            next.put(s.studentId,s);
            completed++;redis.state(generation,"RUNNING",completed,roster.size());
        }
        // 裁剪已不在班级名单的旧快照（转班/删除），冻结学生条目保留并标注。
        next.keySet().retainAll(rosterIds);
        List<ScoreSnapshot> result=new ArrayList<>(next.values());
        if(type!=CalculationTask.Type.INCREMENTAL_PREVIEW) {
            List<ScoreSnapshot> ranked=result.stream().filter(ScoreSnapshot::isParticipating)
                    .sorted(Comparator.comparing((ScoreSnapshot s)->s.total).reversed().thenComparing(s->s.studentId)).toList();
            int rank=0;BigDecimal previousTotal=null;
            for(int i=0;i<ranked.size();i++) {ScoreSnapshot s=ranked.get(i);if(previousTotal==null || s.total.compareTo(previousTotal)!=0)rank=i+1;s.classRank=rank;previousTotal=s.total;}
        }
        scores.saveAll(result);
        head.generation=generation;heads.saveAndFlush(head);
        logs.save(new CalculationLog("COMPLETED",head.scopeKey,generation,0,"students="+result.size()+" type="+type,false));
        // 正式计算完成后给班级学生发站内通知，提醒领取成绩单；增量预览只是核对，不通知。
        if(type!=CalculationTask.Type.INCREMENTAL_PREVIEW) {
            try { scoreReadyNotifier.notifyScoreReady(scope,result,selected); }
            catch(RuntimeException ex) { logs.save(new CalculationLog("NOTIFY_FAILED",head.scopeKey,generation,0,
                    "score-ready notify failed: "+ex.getClass().getSimpleName()+": "+ex.getMessage(),true)); }
        }
        lease.check();
        if(TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){@Override public void beforeCommit(boolean readOnly){lease.check();}});
        return result;
    }
    private ScoreSnapshot frozen(Scope scope,String generation,Student student) {
        ScoreSnapshot s=new ScoreSnapshot();
        s.generation=generation;s.academicYear=scope.academicYear();s.classCode=scope.classCode();
        s.studentId=student.studentId();s.studentNumber=student.studentNumber();
        s.moral=BigDecimal.ZERO;s.academic=BigDecimal.ZERO;s.physical=BigDecimal.ZERO;s.aesthetic=BigDecimal.ZERO;s.labor=BigDecimal.ZERO;
        s.total=BigDecimal.ZERO;s.participating=false;s.classRank=0;s.calculatedAt=Instant.now();
        return s;
    }
    /** 总分变化才写对照：原总分、新总分、各分项对照与最近复核人。 */
    private void writeRevision(Scope scope,Student student,ScoreSnapshot before,ScoreSnapshot after) {
        BigDecimal oldTotal=before!=null?before.total:BigDecimal.ZERO;
        if(oldTotal.compareTo(after.total)==0) return;
        ScoreRevision r=new ScoreRevision();
        r.scopeKey=CalculationRedis.scopeKey(scope);r.studentId=student.studentId();r.generation=after.generation;
        r.beforeTotal=oldTotal.setScale(4,RoundingMode.HALF_UP);r.afterTotal=after.total;
        r.detail="moral:"+(before==null?"0":before.moral.toPlainString())+"->"+after.moral.toPlainString()
                +",academic:"+(before==null?"0":before.academic.toPlainString())+"->"+after.academic.toPlainString()
                +",physical:"+(before==null?"0":before.physical.toPlainString())+"->"+after.physical.toPlainString()
                +",aesthetic:"+(before==null?"0":before.aesthetic.toPlainString())+"->"+after.aesthetic.toPlainString()
                +",labor:"+(before==null?"0":before.labor.toPlainString())+"->"+after.labor.toPlainString();
        r.reviewerId=source.lastReviewerId(scope,student.studentId()).orElse(null);
        revisions.save(r);
    }
    /** SQL is authoritative, including after cache eviction/failure. */
    public List<ScoreSnapshot> results(Scope scope) {
        return heads.findById(CalculationRedis.scopeKey(scope)).filter(h->h.generation!=null)
                .map(h->redis.cached(h.generation).orElseGet(()->{
                    List<ScoreSnapshot> rows=scores.findByGenerationOrderByClassRankAscStudentIdAsc(h.generation);
                    redis.cache(h.generation,rows);return rows;
                })).orElseGet(List::of);
    }
    public void audit(String kind,Scope scope,String generation,int attempt,String message,boolean notifyAdmin,Long actor) {
        independent.executeWithoutResult(status->{
            CalculationLog log=new CalculationLog(kind,CalculationRedis.scopeKey(scope),generation,attempt,message==null?null:message.substring(0,Math.min(1900,message.length())),notifyAdmin);
            log.actorId=actor;logs.saveAndFlush(log);
        });
    }
}
