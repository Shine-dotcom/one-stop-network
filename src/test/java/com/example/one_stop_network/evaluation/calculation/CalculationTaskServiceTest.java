package com.example.one_stop_network.evaluation.calculation;
import com.example.one_stop_network.common.exception.BizException;
import org.junit.jupiter.api.*;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.example.one_stop_network.evaluation.calculation.CalculationSource.*;
class CalculationTaskServiceTest {
    CalculationTaskRepository tasks=mock(CalculationTaskRepository.class);
    CalculationService service=mock(CalculationService.class);
    SubmissionCalculationSource source=mock(SubmissionCalculationSource.class);
    RabbitTemplate rabbit=mock(RabbitTemplate.class);
    ThreadPoolTaskExecutor executor=mock(ThreadPoolTaskExecutor.class);
    PlatformTransactionManager manager=mock(PlatformTransactionManager.class);
    Scope scope=new Scope("2026","A");
    String scopeKey=CalculationRedis.scopeKey(scope);
    CalculationTaskService svc;
    @BeforeEach void setup() {
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(tasks.save(any())).thenAnswer(inv->{ CalculationTask arg=inv.getArgument(0); if(arg.id==null) arg.id=1L; return arg; });
        svc=new CalculationTaskService(tasks,service,source,rabbit,executor,manager,3,30000,20000,"block");
    }
    private CalculationTask task(long id,CalculationTask.Status status,int attempt,CalculationTask.Type type,String students) {
        CalculationTask t=new CalculationTask();
        t.id=id;t.scopeKey=scopeKey;t.academicYear="2026";t.classCode="A";t.type=type;
        t.granularity=students==null?CalculationTask.Granularity.CLASS:CalculationTask.Granularity.STUDENT;
        t.studentIds=students;t.status=status;t.attempt=attempt;t.scheduledAt=Instant.now();t.dispatched=false;
        t.createdAt=Instant.now();t.updatedAt=Instant.now();
        return t;
    }
    @Test void enqueueDeduplicatesQueuedNonManualTasks() {
        CalculationTask existing=task(7L,CalculationTask.Status.QUEUED,0,CalculationTask.Type.FULL,null);
        when(tasks.findByScopeKeyAndStatusOrderByCreatedAtDescIdAsc(scopeKey,CalculationTask.Status.QUEUED)).thenReturn(List.of(existing));
        CalculationTask result=svc.enqueue(scope,CalculationTask.Type.FULL,null,CalculationTask.Granularity.CLASS,"closed",null,Instant.now(),false);
        assertEquals(7L,result.id);
        verify(tasks,never()).save(any());
    }
    @Test void enqueueFutureTaskWaitsForScannerWithoutDispatch() {
        CalculationTask t=svc.enqueue(scope,CalculationTask.Type.FULL,null,CalculationTask.Granularity.CLASS,"closed",null,Instant.now().plus(Duration.ofMinutes(20)),false);
        assertEquals(CalculationTask.Status.QUEUED,t.status);
        assertFalse(t.dispatched);
        verify(rabbit,never()).convertAndSend(anyString(),anyString(),(Object)any());
    }
    @Test void dueTaskIsDispatchedImmediatelyOnEnqueue() {
        svc.enqueue(scope,CalculationTask.Type.FULL,null,CalculationTask.Granularity.CLASS,"manual",9L,Instant.now(),true);
        verify(rabbit).convertAndSend(eq(CalculationQueue.EXCHANGE_NAME),eq(CalculationQueue.ROUTING_KEY),anyString());
    }
    @Test void dispatchFailureLeavesTaskForScannerRetry() {
        doThrow(new org.springframework.amqp.AmqpException("broker down")).when(rabbit).convertAndSend(anyString(),anyString(),(Object)any());
        CalculationTask t=svc.enqueue(scope,CalculationTask.Type.FULL,null,CalculationTask.Granularity.CLASS,"manual",9L,Instant.now(),true);
        assertFalse(t.dispatched);
    }
    @Test void handleRunsCalculationAndMarksSuccess() {
        CalculationTask t=task(5L,CalculationTask.Status.QUEUED,0,CalculationTask.Type.FULL,null);
        when(tasks.findById(5L)).thenReturn(Optional.of(t));
        svc.handle(5L);
        verify(service).recalculate(scope,null,CalculationTask.Type.FULL);
        assertEquals(CalculationTask.Status.SUCCESS,t.status);
    }
    @Test void lockConflictRequeuesWithoutCountingAttempt() {
        CalculationTask t=task(5L,CalculationTask.Status.QUEUED,0,CalculationTask.Type.FULL,null);
        when(tasks.findById(5L)).thenReturn(Optional.of(t));
        when(service.recalculate(any(),any(),any())).thenThrow(new CalculationRedis.LockBusyException("busy"));
        svc.handle(5L);
        assertEquals(CalculationTask.Status.QUEUED,t.status);
        assertEquals(0,t.attempt);
        assertFalse(t.dispatched);
        assertTrue(t.scheduledAt.isAfter(Instant.now()));
        verify(service,never()).audit(any(),any(),any(),anyInt(),any(),anyBoolean(),any());
    }
    @Test void failuresBackOffExponentiallyUntilMaxAttemptsThenFail() {
        CalculationTask t=task(5L,CalculationTask.Status.QUEUED,0,CalculationTask.Type.FULL,null);
        when(tasks.findById(5L)).thenReturn(Optional.of(t));
        when(service.recalculate(any(),any(),any())).thenThrow(new IllegalStateException("boom"));
        Instant before=Instant.now();
        svc.handle(5L);
        assertEquals(1,t.attempt);
        assertEquals(CalculationTask.Status.QUEUED,t.status);
        assertTrue(t.scheduledAt.isAfter(before.plusMillis(29000)));
        svc.handle(5L);
        assertEquals(2,t.attempt);
        assertTrue(t.scheduledAt.isAfter(before.plusMillis(59000)));
        svc.handle(5L);
        assertEquals(CalculationTask.Status.FAILED,t.status);
        assertEquals(3,t.attempt);
        verify(service,times(3)).recalculate(scope,null,CalculationTask.Type.FULL);
        verify(service).audit(eq("FAILED"),eq(scope),any(),eq(3),any(),eq(true),any());
    }
    @Test void retryBlockedTaskRequiresPendingRecordsResolved() {
        CalculationTask t=task(6L,CalculationTask.Status.BLOCKED,0,CalculationTask.Type.FULL,null);
        when(tasks.findById(6L)).thenReturn(Optional.of(t));
        when(source.pendingCount(scope)).thenReturn(3L);
        assertThrows(BizException.class,()->svc.retry(6L));
        verify(tasks,never()).save(any());
    }
    @Test void retryFailedTaskResetsAttemptsAndDispatches() {
        CalculationTask t=task(6L,CalculationTask.Status.FAILED,3,CalculationTask.Type.FULL,null);
        when(tasks.findById(6L)).thenReturn(Optional.of(t));
        CalculationTask retried=svc.retry(6L);
        assertEquals(CalculationTask.Status.QUEUED,retried.status);
        assertEquals(0,retried.attempt);
        verify(rabbit).convertAndSend(eq(CalculationQueue.EXCHANGE_NAME),eq(CalculationQueue.ROUTING_KEY),eq("6"));
    }
    @Test void dispatchDueSendsDueTasksAndRecoversStaleRunning() {
        CalculationTask due=task(9L,CalculationTask.Status.QUEUED,0,CalculationTask.Type.FULL,null);
        due.dispatched=false;due.scheduledAt=Instant.now().minusSeconds(5);
        CalculationTask stale=task(10L,CalculationTask.Status.RUNNING,1,CalculationTask.Type.FULL,null);
        stale.updatedAt=Instant.now().minus(Duration.ofMinutes(31));
        when(tasks.findByStatusAndDispatchedFalseAndScheduledAtLessThanEqualOrderByScheduledAtAscIdAsc(eq(CalculationTask.Status.QUEUED),any())).thenReturn(List.of(due));
        when(tasks.findByStatusAndUpdatedAtLessThanOrderByUpdatedAtAscIdAsc(eq(CalculationTask.Status.RUNNING),any())).thenReturn(List.of(stale));
        when(tasks.findById(10L)).thenReturn(Optional.of(stale));
        svc.dispatchDue();
        verify(rabbit).convertAndSend(eq(CalculationQueue.EXCHANGE_NAME),eq(CalculationQueue.ROUTING_KEY),eq("9"));
        assertTrue(due.dispatched);
        assertEquals(CalculationTask.Status.QUEUED,stale.status);
    }
    @Test void studentSelectionSerializesAndParsesStably() {
        assertEquals("1,2,3",CalculationTaskService.serialize(Set.of(3L,1L,2L)));
        assertNull(CalculationTaskService.serialize(null));
        assertEquals(new LinkedHashSet<>(List.of(1L,3L)),CalculationTaskService.parse("1,3"));
        assertNull(CalculationTaskService.parse(null));
    }
}
