package com.example.one_stop_network.survey.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** 事务提交后异步触发问卷附件水印处理，失败不会回滚已经落库的上传操作。 */
@Component
public class SurveyFileWatermarkListener {

    private static final Logger log = LoggerFactory.getLogger(SurveyFileWatermarkListener.class);

    private final SurveyFileWatermarkWorker worker;

    public SurveyFileWatermarkListener(SurveyFileWatermarkWorker worker) {
        this.worker = worker;
    }

    @Async("watermarkExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onUploaded(SurveyFileUploadedEvent event) {
        try {
            worker.process(event);
        } catch (Exception ex) {
            log.error("问卷附件 {} 水印任务异常", event.fileId(), ex);
            try {
                worker.markFailed(event.fileId(), "水印生成失败，请重新上传");
            } catch (Exception inner) {
                log.error("问卷附件 {} 失败状态写入异常", event.fileId(), inner);
            }
        }
    }
}
