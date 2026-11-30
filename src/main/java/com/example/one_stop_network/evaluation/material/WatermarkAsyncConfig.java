package com.example.one_stop_network.evaluation.material;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 水印专用线程池：与请求线程隔离，避免大文件处理阻塞上传接口。
 * 队列满时回退到提交线程执行（CallerRuns），宁可慢也不丢任务。
 */
@Configuration
@EnableAsync
public class WatermarkAsyncConfig {
    @Bean("watermarkExecutor")
    public ThreadPoolTaskExecutor watermarkExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(32);
        executor.setThreadNamePrefix("watermark-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(20);
        executor.initialize();
        return executor;
    }
}
