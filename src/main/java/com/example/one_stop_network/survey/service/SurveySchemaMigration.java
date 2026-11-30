package com.example.one_stop_network.survey.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 问卷表结构兼容修补：项目使用 ddl-auto=update，Hibernate 不会放宽历史列约束。
 *
 * <p>早期问卷骨架把 survey_response.submitted_at 建成了 NOT NULL；引入草稿答卷后
 * 该列在草稿阶段必须允许为空。这里在启动时幂等地放宽约束，保证老库也能正常保存草稿。</p>
 */
@Component
public class SurveySchemaMigration implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SurveySchemaMigration.class);

    private final JdbcTemplate jdbc;

    public SurveySchemaMigration(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            jdbc.execute("ALTER TABLE survey_response ALTER COLUMN submitted_at DROP NOT NULL");
        } catch (Exception ex) {
            log.warn("放宽 survey_response.submitted_at 约束失败：{}", ex.getMessage());
        }
    }
}
