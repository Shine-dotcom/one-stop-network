package com.example.one_stop_network.news.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 新闻定时任务：超过 N 天（默认 4 天）未审核的新闻自动打回。
 * 逐条独立事务处理，单条失败不影响其它新闻。
 */
@Component
public class NewsScheduler {

    private static final Logger log = LoggerFactory.getLogger(NewsScheduler.class);

    private final NewsService newsService;

    public NewsScheduler(NewsService newsService) {
        this.newsService = newsService;
    }

    @Scheduled(fixedDelayString = "${app.news.scheduler-delay-ms:60000}")
    public void scan() {
        for (Long id : newsService.listExpiredReviewIds()) {
            try {
                newsService.autoRejectOne(id);
            } catch (Exception e) {
                log.warn("新闻 {} 超时自动打回失败", id, e);
            }
        }
    }
}
