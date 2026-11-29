package com.example.one_stop_network.evaluation.submission;

import com.example.one_stop_network.evaluation.repository.EvaluationPeriodRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

/** Windows are enforced on every write; this job emits the eventual close calculation trigger. */
@Component
public class EvaluationPeriodScheduler {
    private final EvaluationPeriodRepository periods;
    private final ApplicationEventPublisher events;
    public EvaluationPeriodScheduler(EvaluationPeriodRepository periods,ApplicationEventPublisher events) { this.periods=periods;this.events=events; }
    @Scheduled(fixedDelayString="${evaluation.period-scan-ms:60000}")
    @Transactional
    public void closeDuePeriods() {
        for(var candidate:periods.findByEnabledTrueAndArchivedFalseAndCloseAtLessThanEqual(Instant.now())) {
            var p=periods.lockById(candidate.getId()).orElseThrow();
            if(!p.isEnabled() || p.isArchived() || p.getCloseAt().isAfter(Instant.now())) continue;
            p.setEnabled(false); periods.save(p);
            events.publishEvent(new EvaluationChangedEvent(p.getId(),null,EvaluationChangedEvent.Kind.PERIOD_CLOSED));
        }
    }
}
