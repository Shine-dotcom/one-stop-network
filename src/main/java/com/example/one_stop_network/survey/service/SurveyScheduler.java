package com.example.one_stop_network.survey.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 问卷定时任务：到达截止时间自动关闭，不再接收答卷。
 * 逐条独立处理，单条失败不影响其它问卷。
 */
@Component
public class SurveyScheduler {

    private static final Logger log = LoggerFactory.getLogger(SurveyScheduler.class);

    private final SurveyService surveyService;

    public SurveyScheduler(SurveyService surveyService) {
        this.surveyService = surveyService;
    }

    @Scheduled(fixedDelayString = "${app.survey.scheduler-delay-ms:60000}")
    public void autoClose() {
        for (Long id : surveyService.listExpiredSurveyIds()) {
            try {
                surveyService.autoCloseOne(id);
            } catch (Exception e) {
                log.warn("问卷 {} 截止自动关闭失败", id, e);
            }
        }
    }
}
