package com.example.one_stop_network.evaluation.submission;

import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;

class EvaluationPeriodSchedulerTest {
    @Test void scanDelegatesToTransactionalPeriodService() {
        var service = mock(EvaluationPeriodService.class);
        new EvaluationPeriodScheduler(service).scan();
        verify(service, times(1)).scheduledTick();
    }
}
