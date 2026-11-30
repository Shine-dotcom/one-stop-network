package com.example.one_stop_network.evaluation.submission;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 周期扫描：自动开启、临期提醒、自动关闭。
 * 所有写操作在 Service 内加行锁并二次校验，扫描间隔不影响正确性。
 */
@Component
public class EvaluationPeriodScheduler {
    private final EvaluationPeriodService periods;

    public EvaluationPeriodScheduler(EvaluationPeriodService periods) {
        this.periods = periods;
    }

    @Scheduled(fixedDelayString = "${evaluation.period-scan-ms:60000}")
    public void scan() {
        periods.scheduledTick();
    }
}
