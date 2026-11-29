package com.example.one_stop_network.evaluation.calculation;

import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 计算任务队列：消息体为 taskId 字符串。队列声明与消费由 RabbitAdmin/默认监听容器负责，
 * missing-queues-fatal=false 保证本地 RabbitMQ 未启动时应用照常启动（见 application.properties）。
 */
@Configuration
public class CalculationQueue {
    public static final String EXCHANGE_NAME="evaluation-calculation";
    public static final String ROUTING_KEY="calculation-task";

    @Bean
    public Queue calculationTaskQueue(@Value("${evaluation.calculation.queue:evaluation-calculation-tasks}") String name) {
        return QueueBuilder.durable(name).build();
    }
    @Bean
    public DirectExchange calculationTaskExchange() {
        return ExchangeBuilder.directExchange(EXCHANGE_NAME).durable(true).build();
    }
    @Bean
    public Binding calculationTaskBinding(Queue calculationTaskQueue, DirectExchange calculationTaskExchange) {
        return BindingBuilder.bind(calculationTaskQueue).to(calculationTaskExchange).with(ROUTING_KEY);
    }
    /** 计算执行线程池：控制并发消费，配合班级锁避免重复计算。 */
    @Bean
    public ThreadPoolTaskExecutor calculationExecutor() {
        ThreadPoolTaskExecutor executor=new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("evaluation-calc-");
        return executor;
    }
}
