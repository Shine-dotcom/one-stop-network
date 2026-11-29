package com.example.one_stop_network.evaluation.submission;

import com.example.one_stop_network.evaluation.domain.EvaluationPeriod;
import com.example.one_stop_network.evaluation.repository.EvaluationPeriodRepository;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EvaluationPeriodSchedulerTest {
    @Test void scheduledCloseDisablesChannelAndEmitsOneCalculationTrigger() {
        var repo=mock(EvaluationPeriodRepository.class);var events=mock(ApplicationEventPublisher.class);
        var p=new EvaluationPeriod();p.setId(3L);p.setEnabled(true);p.setCloseAt(Instant.now().minusSeconds(10));
        when(repo.findByEnabledTrueAndArchivedFalseAndCloseAtLessThanEqual(any())).thenReturn(List.of(p));
        when(repo.lockById(3L)).thenReturn(Optional.of(p));
        var scheduler=new EvaluationPeriodScheduler(repo,events);scheduler.closeDuePeriods();scheduler.closeDuePeriods();
        assertFalse(p.isEnabled());verify(repo,times(1)).save(p);
        verify(events,times(1)).publishEvent(new EvaluationChangedEvent(3L,null,EvaluationChangedEvent.Kind.PERIOD_CLOSED));
    }
    @Test void archiveBetweenScanAndLockDoesNotTriggerRecalculation() {
        var repo=mock(EvaluationPeriodRepository.class);var events=mock(ApplicationEventPublisher.class);
        var p=new EvaluationPeriod();p.setId(3L);p.setEnabled(true);p.setArchived(true);p.setCloseAt(Instant.now().minusSeconds(10));
        when(repo.findByEnabledTrueAndArchivedFalseAndCloseAtLessThanEqual(any())).thenReturn(List.of(p));
        when(repo.lockById(3L)).thenReturn(Optional.of(p));
        new EvaluationPeriodScheduler(repo,events).closeDuePeriods();
        verifyNoInteractions(events);verify(repo,never()).save(any());
    }
}
