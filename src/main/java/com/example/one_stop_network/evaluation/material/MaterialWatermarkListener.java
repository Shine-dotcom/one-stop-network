package com.example.one_stop_network.evaluation.material;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** 事务提交后异步触发水印处理，失败不会回滚已经落库的申报操作。 */
@Component
public class MaterialWatermarkListener {
    private static final Logger log = LoggerFactory.getLogger(MaterialWatermarkListener.class);

    private final MaterialWatermarkWorker worker;

    public MaterialWatermarkListener(MaterialWatermarkWorker worker) {
        this.worker = worker;
    }

    @Async("watermarkExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onUploaded(MaterialUploadedEvent event) {
        try {
            worker.process(event);
        } catch (Exception ex) {
            // 兜底：任务级异常不应让材料永远停留在 PROCESSING。
            log.error("材料 {} 水印任务异常", event.materialId(), ex);
            try {
                worker.markFailed(event.materialId(), "水印生成失败，请重新上传");
            } catch (Exception inner) {
                log.error("材料 {} 失败状态写入异常", event.materialId(), inner);
            }
        }
    }
}
