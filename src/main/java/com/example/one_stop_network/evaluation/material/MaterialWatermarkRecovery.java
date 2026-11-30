package com.example.one_stop_network.evaluation.material;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/**
 * 清理“永远生成中”的僵尸材料：
 * 启动时把上次进程遗留的 PROCESSING 全部置为失败；运行期定时清超时任务。
 */
@Component
public class MaterialWatermarkRecovery implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(MaterialWatermarkRecovery.class);
    private static final String REASON = "水印任务中断，请重新上传";

    private final EvaluationMaterialRepository repository;

    @Value("${app.watermark.stale-minutes:5}")
    private long staleMinutes = 5;

    public MaterialWatermarkRecovery(EvaluationMaterialRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        int recovered = repository.failStale(MaterialStatus.PROCESSING, MaterialStatus.FAILED,
                Instant.now().plusSeconds(60), "服务重启导致水印中断，请重新上传");
        if (recovered > 0) log.info("已将 {} 份遗留的水印中材料标记为失败", recovered);
    }

    @Scheduled(fixedDelayString = "${app.watermark.sweep-ms:300000}", initialDelayString = "${app.watermark.sweep-ms:300000}")
    @Transactional
    public void sweep() {
        int failed = repository.failStale(MaterialStatus.PROCESSING, MaterialStatus.FAILED,
                Instant.now().minus(Duration.ofMinutes(Math.max(1, staleMinutes))), REASON);
        if (failed > 0) log.warn("{} 份材料水印超时，已标记为失败", failed);
    }
}
