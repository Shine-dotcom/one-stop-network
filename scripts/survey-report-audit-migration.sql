-- 问卷统计图表（5.x 结果可视化与权限）审计迁移
-- 背景：evaluation_audit_log.object_type 是数据库级枚举白名单。
--      问卷截止管理此前已使用 SURVEY 枚举值，但历史库的 check 约束未包含 SURVEY，
--      写入 SURVEY_REPORT_VIEWED / SURVEY_REPORT_EXPORTED 时会因约束冲突整笔回滚
--      （Hibernate 的 ddl-auto=update 不会修改已有 check 约束）。
-- 处理：放宽 object_type 白名单，追加 SURVEY；其余枚举值保持不变。
-- 幂等：先 DROP IF EXISTS 再 ADD，可重复执行。

ALTER TABLE evaluation_audit_log DROP CONSTRAINT IF EXISTS evaluation_audit_log_object_type_check;
ALTER TABLE evaluation_audit_log ADD CONSTRAINT evaluation_audit_log_object_type_check
    CHECK (object_type IN ('SUBMISSION', 'MATERIAL', 'PERIOD', 'STUDENT', 'SCORE', 'GRADE_IMPORT',
                           'STUDENT_IMPORT', 'TEACHER', 'TEACHER_IMPORT',
                           'WATERMARK_STYLE', 'USER_ROLE', 'CALCULATION_TASK', 'SURVEY', 'AUDIT_LOG'));
