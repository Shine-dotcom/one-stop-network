package com.example.one_stop_network.evaluation.calculation;
import org.junit.jupiter.api.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;
import java.util.*;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.example.one_stop_network.evaluation.calculation.CalculationSource.*;
class CalculationServiceTest {
    CalculationSource source=mock(CalculationSource.class);
    CalculationRedis redis=mock(CalculationRedis.class);
    CalculationRedis.Lease lease=mock(CalculationRedis.Lease.class);
    ScoreSnapshotRepository scores=mock(ScoreSnapshotRepository.class);
    CalculationHeadRepository heads=mock(CalculationHeadRepository.class);
    CalculationLogRepository logs=mock(CalculationLogRepository.class);
    ScoreRevisionRepository revisions=mock(ScoreRevisionRepository.class);
    ScoreReadyNotifier scoreReadyNotifier=mock(ScoreReadyNotifier.class);
    PlatformTransactionManager manager=mock(PlatformTransactionManager.class);
    Scope scope=new Scope("2026","A");
    CalculationService service;
    @BeforeEach void setup() {
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(redis.acquire(scope)).thenReturn(lease);
        when(heads.findById(anyString())).thenReturn(Optional.empty());
        service=new CalculationService(source,redis,scores,heads,logs,revisions,scoreReadyNotifier,manager);
    }
    private ScoreSnapshot snapshot(long id,String number,String total,int rank) {
        ScoreSnapshot s=new ScoreSnapshot();
        s.generation="prev";s.academicYear="2026";s.classCode="A";s.studentId=id;s.studentNumber=number;
        s.moral=BigDecimal.ZERO;s.academic=new BigDecimal(total);s.physical=BigDecimal.ZERO;s.aesthetic=BigDecimal.ZERO;s.labor=BigDecimal.ZERO;
        s.total=new BigDecimal(total);s.classRank=rank;s.participating=true;s.calculatedAt=java.time.Instant.now();
        return s;
    }
    private ScoreSnapshot find(List<ScoreSnapshot> list,long id) { return list.stream().filter(s->s.studentId==id).findFirst().orElseThrow(); }
    @Test void fullMarksFrozenInsteadOfDroppingAndExcludesFromRanking() {
        when(source.students(scope)).thenReturn(List.of(new Student(1L,"S1",false),new Student(2L,"S2",true)));
        when(source.approvedRecords(scope,1L)).thenReturn(List.of(new ApprovedRecord(9L,Category.MORAL,new BigDecimal("10"))));
        service.recalculate(scope,null, CalculationTask.Type.FULL);
        verify(source,never()).approvedRecords(scope,2L);
        verify(scores).saveAll(argThat((List<ScoreSnapshot> list)->{
            ScoreSnapshot s1=find(list,1L),s2=find(list,2L);
            return s1.isParticipating() && s1.classRank==1 && s1.total.compareTo(new BigDecimal("27.0000"))==0
                && !s2.isParticipating() && s2.classRank==0 && s2.total.compareTo(BigDecimal.ZERO)==0;
        }));
        verify(redis).cache(anyString(),argThat((List<ScoreSnapshot> list)->find(list,2L).total.compareTo(BigDecimal.ZERO)==0));
    }
    @Test void previewKeepsPreviousRanksWhileUpdatingStudentScores() {
        CalculationHead h=new CalculationHead("key");h.generation="prev";
        when(heads.findById(anyString())).thenReturn(Optional.of(h));
        when(scores.findByGenerationOrderByClassRankAscStudentIdAsc("prev")).thenReturn(List.of(snapshot(1L,"S1","5.0000",2),snapshot(2L,"S2","9.0000",1)));
        when(source.students(scope)).thenReturn(List.of(new Student(1L,"S1",false),new Student(2L,"S2",false)));
        when(source.approvedRecords(scope,1L)).thenReturn(List.of(new ApprovedRecord(9L,Category.ACADEMIC,new BigDecimal("20"))));
        service.recalculate(scope,Set.of(1L),CalculationTask.Type.INCREMENTAL_PREVIEW);
        verify(scores).saveAll(argThat((List<ScoreSnapshot> list)->{
            ScoreSnapshot s1=find(list,1L),s2=find(list,2L);
            return s1.classRank==2 && s1.total.compareTo(new BigDecimal("39.0000"))==0
                && s2.classRank==1 && s2.total.compareTo(new BigDecimal("9.0000"))==0;
        }));
    }
    @Test void reconsiderationReranksAndWritesRevisionWhenTotalChanges() {
        CalculationHead h=new CalculationHead("key");h.generation="prev";
        when(heads.findById(anyString())).thenReturn(Optional.of(h));
        when(scores.findByGenerationOrderByClassRankAscStudentIdAsc("prev")).thenReturn(List.of(snapshot(1L,"S1","5.0000",2),snapshot(2L,"S2","9.0000",1)));
        when(source.students(scope)).thenReturn(List.of(new Student(1L,"S1",false),new Student(2L,"S2",false)));
        when(source.approvedRecords(scope,1L)).thenReturn(List.of(new ApprovedRecord(9L,Category.ACADEMIC,new BigDecimal("20"))));
        when(source.lastReviewerId(scope,1L)).thenReturn(Optional.of(77L));
        service.recalculate(scope,Set.of(1L),CalculationTask.Type.RECONSIDERATION);
        verify(scores).saveAll(argThat((List<ScoreSnapshot> list)->find(list,1L).classRank==1 && find(list,2L).classRank==2));
        verify(revisions).save(argThat((ScoreRevision r)->r.studentId==1L && r.reviewerId==77L
            && r.beforeTotal.compareTo(new BigDecimal("5.0000"))==0 && r.afterTotal.compareTo(new BigDecimal("39.0000"))==0
            && r.detail.contains("academic:5.0000->20")));
    }
    @Test void reconsiderationSkipsRevisionWhenTotalUnchanged() {
        CalculationHead h=new CalculationHead("key");h.generation="prev";
        when(heads.findById(anyString())).thenReturn(Optional.of(h));
        when(scores.findByGenerationOrderByClassRankAscStudentIdAsc("prev")).thenReturn(List.of(snapshot(1L,"S1","27.0000",1)));
        when(source.students(scope)).thenReturn(List.of(new Student(1L,"S1",false)));
        // 德育 10.05 + 基本分 12 超过 20 分上限，封顶后与上一版本一致（其余四项基本分 19 → 总分 27）
        when(source.approvedRecords(scope,1L)).thenReturn(List.of(new ApprovedRecord(9L,Category.MORAL,new BigDecimal("10.05"))));
        service.recalculate(scope,Set.of(1L),CalculationTask.Type.RECONSIDERATION);
        verify(revisions,never()).save(any());
        verify(scores).saveAll(argThat((List<ScoreSnapshot> list)->find(list,1L).total.compareTo(new BigDecimal("27.0000"))==0 && find(list,1L).classRank==1));
    }
    @Test void lockConflictPropagatesForQueueReordering() {
        when(redis.acquire(scope)).thenThrow(new CalculationRedis.LockBusyException("busy"));
        assertThrows(CalculationRedis.LockBusyException.class,()->service.recalculate(scope,null,CalculationTask.Type.FULL));
        verify(scores,never()).saveAll(any());
    }
    @Test void sqlFailureIsSingleAttemptAndDoesNotPublishCache() {
        when(source.students(scope)).thenReturn(List.of());
        when(scores.saveAll(any())).thenThrow(new IllegalStateException("database failed"));
        assertThrows(IllegalStateException.class,()->service.recalculate(scope,null,CalculationTask.Type.FULL));
        verify(redis,times(1)).acquire(scope);
        verify(manager,times(1)).rollback(any());
        verify(heads,never()).saveAndFlush(any());
        verify(redis,never()).cache(anyString(),anyList());
    }
    @Test void resultsUseLastCompletedSqlGenerationWithoutRedis() {
        CalculationHead h=new CalculationHead("key");h.generation="previous";
        when(heads.findById(anyString())).thenReturn(Optional.of(h));
        when(scores.findByGenerationOrderByClassRankAscStudentIdAsc("previous")).thenReturn(List.of());
        when(redis.cached("previous")).thenReturn(Optional.empty());
        assertTrue(service.results(scope).isEmpty());
        verify(redis).cached("previous");verify(redis).cache("previous",List.of());
    }
}
