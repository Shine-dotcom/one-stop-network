package com.example.one_stop_network.news.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 开启 Spring 定时任务：支撑“4 天未审核自动打回”与“定时发布到点上架”。
 */
@Configuration
@EnableScheduling
public class NewsSchedulingConfig {
}
