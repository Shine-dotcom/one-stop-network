package com.example.one_stop_network.evaluation.calculation;
import com.example.one_stop_network.evaluation.submission.EvaluationChangedEvent;
import org.junit.jupiter.api.*;
import java.time.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.example.one_stop_network.evaluation.calculation.CalculationSource.*;
class CalculationTriggersTest {
    CalculationTaskService tasks=mock(CalculationTaskService.class);
    SubmissionCalculationSource source=mock(SubmissionCalculationSource.class);
    CalculationTriggers triggers=new CalculationTriggers(tasks,source,"Asia/Shanghai",20,"block");
    Scope scope=new Scope("2026","A");
    @Test void periodClosedBlocksWhenPendingRecordsRemain() {
        when(source.scope(1L)).thenReturn(scope);
        when(source.pendingCount(scope)).thenReturn(3L);
        triggers.changed(new EvaluationChangedEvent(1L,null, EvaluationChangedEvent.Kind.PERIOD_CLOSED));
        verify(tasks).enqueueBlocked(eq(scope),eq(CalculationTask.Granularity.CLASS),contains("3"));
        verify(tasks,never()).enqueue(any(),any(),any(),any(),any(),any(),any(),anyBoolean());
    }
    @Test void periodClosedEnqueuesBufferedFullTaskWhenRecordsComplete() {
        when(source.scope(1L)).thenReturn(scope);
        when(source.pendingCount(scope)).thenReturn(0L);
        triggers.changed(new EvaluationChangedEvent(1L,null, EvaluationChangedEvent.Kind.PERIOD_CLOSED));
        verify(tasks).enqueue(eq(scope),eq(CalculationTask.Type.FULL),isNull(),eq(CalculationTask.Granularity.CLASS),
                any(),isNull(),argThat((Instant at)->at.isAfter(Instant.now().plus(Duration.ofMinutes(19)))),eq(false));
        verify(tasks,never()).enqueueBlocked(any(),any(),any());
    }
    @Test void continuePolicyCalculatesDespitePendingRecords() {
        CalculationTriggers lenientTriggers=new CalculationTriggers(tasks,source,"Asia/Shanghai",20,"continue");
        when(source.scope(1L)).thenReturn(scope);
        when(source.pendingCount(scope)).thenReturn(5L);
        lenientTriggers.changed(new EvaluationChangedEvent(1L,null, EvaluationChangedEvent.Kind.PERIOD_CLOSED));
        verify(tasks).enqueue(eq(scope),eq(CalculationTask.Type.FULL),isNull(),any(),any(),isNull(),any(),eq(false));
        verify(tasks,never()).enqueueBlocked(any(),any(),any());
    }
    @Test void studentChangedEnqueuesReconsiderationForThatStudentOnly() {
        when(source.scope(1L)).thenReturn(scope);
        triggers.changed(new EvaluationChangedEvent(1L,5L, EvaluationChangedEvent.Kind.STUDENT_CHANGED));
        verify(tasks).enqueue(eq(scope),eq(CalculationTask.Type.RECONSIDERATION),eq(Set.of(5L)),
                eq(CalculationTask.Granularity.STUDENT),any(),isNull(),argThat((Instant at)->!at.isAfter(Instant.now())),eq(false));
    }
    @Test void archivedPeriodsNeverEnqueueTasks() {
        when(source.archived(1L)).thenReturn(true);
        triggers.changed(new EvaluationChangedEvent(1L,5L, EvaluationChangedEvent.Kind.PERIOD_CLOSED));
        triggers.changed(new EvaluationChangedEvent(1L,null, EvaluationChangedEvent.Kind.PERIOD_ARCHIVED));
        verifyNoInteractions(tasks);
    }
    @Test void nightlyGroupsYesterdayStudentsByScopeForPreview() {
        Scope other=new Scope("2026","B");
        when(source.changedStudents(any(),any())).thenReturn(Set.of(
                new ChangedStudent(scope,1L),new ChangedStudent(scope,2L),new ChangedStudent(other,3L)));
        triggers.nightly();
        verify(tasks).enqueue(eq(scope),eq(CalculationTask.Type.INCREMENTAL_PREVIEW),
                argThat((Set<Long> set)->set.size()==2 && set.containsAll(Set.of(1L,2L))),
                eq(CalculationTask.Granularity.STUDENT),any(),isNull(),any(),eq(false));
        verify(tasks).enqueue(eq(other),eq(CalculationTask.Type.INCREMENTAL_PREVIEW),eq(Set.of(3L)),
                eq(CalculationTask.Granularity.STUDENT),any(),isNull(),any(),eq(false));
    }
}
