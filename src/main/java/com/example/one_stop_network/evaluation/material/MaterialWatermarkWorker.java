package com.example.one_stop_network.evaluation.material;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 独立事务执行水印调用与状态写回，避免长耗时事务占住数据库连接。 */
@Service
public class MaterialWatermarkWorker {
    private static final Logger log = LoggerFactory.getLogger(MaterialWatermarkWorker.class);

    private final EvaluationMaterialRepository repository;
    private final WatermarkClient client;

    public MaterialWatermarkWorker(EvaluationMaterialRepository repository, WatermarkClient client) {
        this.repository = repository;
        this.client = client;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void process(MaterialUploadedEvent event) {
        var material = repository.findById(event.materialId()).orElse(null);
        if (material == null || material.getStatus() != MaterialStatus.PROCESSING) return;
        // 连续上传覆盖时，旧任务不得覆盖新任务的结果。
        if (!java.util.Objects.equals(material.getUploadToken(), event.token())) return;
        try {
            var result = client.apply(event.original(), event.content(), event.style());
            material.markReady(result);
        } catch (WatermarkException ex) {
            log.warn("材料 {} 水印失败：{}", event.materialId(), ex.getMessage());
            material.markFailed(ex.getMessage());
        }
        repository.save(material);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(Long materialId, String reason) {
        repository.findById(materialId).ifPresent(material -> {
            if (material.getStatus() != MaterialStatus.READY) {
                material.markFailed(reason);
                repository.save(material);
            }
        });
    }
}
