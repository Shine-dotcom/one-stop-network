package com.example.one_stop_network.survey.service;

import com.example.one_stop_network.evaluation.material.WatermarkException;
import com.example.one_stop_network.survey.entity.SurveyFile;
import com.example.one_stop_network.survey.enums.SurveyFileStatus;
import com.example.one_stop_network.survey.repository.SurveyFileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/** 独立事务执行问卷附件的水印调用与状态写回，避免长耗时事务占住数据库连接。 */
@Service
public class SurveyFileWatermarkWorker {

    private static final Logger log = LoggerFactory.getLogger(SurveyFileWatermarkWorker.class);

    private final SurveyFileRepository repository;
    private final com.example.one_stop_network.evaluation.material.WatermarkClient client;

    public SurveyFileWatermarkWorker(SurveyFileRepository repository,
                                     com.example.one_stop_network.evaluation.material.WatermarkClient client) {
        this.repository = repository;
        this.client = client;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void process(SurveyFileUploadedEvent event) {
        SurveyFile file = repository.findById(event.fileId()).orElse(null);
        if (file == null || file.getStatus() != SurveyFileStatus.PROCESSING) return;
        if (!Objects.equals(file.getUploadToken(), event.token())) return;
        try {
            var result = client.apply(event.original(), event.content(), event.style());
            file.markReady(result.bytes(), result.contentType(), true);
        } catch (WatermarkException ex) {
            log.warn("问卷附件 {} 水印失败：{}", event.fileId(), ex.getMessage());
            file.markFailed(ex.getMessage());
        }
        repository.save(file);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(Long fileId, String reason) {
        repository.findById(fileId).ifPresent(file -> {
            if (file.getStatus() != SurveyFileStatus.READY) {
                file.markFailed(reason);
                repository.save(file);
            }
        });
    }
}
