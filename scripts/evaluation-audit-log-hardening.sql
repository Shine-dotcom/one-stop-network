-- 综测审计日志与软删除加固脚本（PostgreSQL 16+，可重复执行）
--
-- 使用时机：应用首次启动、Hibernate 已创建新表/新列后，由管理员在业务低峰执行一次。
-- 作用：
--   1. 为历史库补齐申报、材料、成绩导入批次的软删除列；
--   2. 给 evaluation_audit_log 与 evaluation_audit_access_log 增加数据库级只追加触发器，
--      任何 UPDATE/DELETE 都会被拒绝，作为应用层 @Immutable 之外的第二道保护；
--   3. 不创建任何清理、归档删除或修改日志的入口。
--
-- 注意：审计日志按学年归档，保留期不少于学年结束后 5 年；本脚本不会删除任何日志。

ALTER TABLE evaluation_submission ADD COLUMN IF NOT EXISTS deleted boolean DEFAULT false;
ALTER TABLE evaluation_submission ADD COLUMN IF NOT EXISTS deleted_at timestamp(6) with time zone;
ALTER TABLE evaluation_submission ADD COLUMN IF NOT EXISTS deleted_by bigint;
ALTER TABLE evaluation_submission ADD COLUMN IF NOT EXISTS delete_reason varchar(1000);

ALTER TABLE evaluation_material ADD COLUMN IF NOT EXISTS deleted boolean DEFAULT false;
ALTER TABLE evaluation_material ADD COLUMN IF NOT EXISTS deleted_at timestamp(6) with time zone;
ALTER TABLE evaluation_material ADD COLUMN IF NOT EXISTS deleted_by bigint;
ALTER TABLE evaluation_material ADD COLUMN IF NOT EXISTS delete_reason varchar(1000);

ALTER TABLE evaluation_grade_import ADD COLUMN IF NOT EXISTS deleted boolean DEFAULT false;
ALTER TABLE evaluation_grade_import ADD COLUMN IF NOT EXISTS deleted_at timestamp(6) with time zone;
ALTER TABLE evaluation_grade_import ADD COLUMN IF NOT EXISTS deleted_by bigint;
ALTER TABLE evaluation_grade_import ADD COLUMN IF NOT EXISTS delete_reason varchar(1000);

UPDATE evaluation_submission SET deleted = false WHERE deleted IS NULL;
UPDATE evaluation_material SET deleted = false WHERE deleted IS NULL;
UPDATE evaluation_grade_import SET deleted = false WHERE deleted IS NULL;

CREATE OR REPLACE FUNCTION evaluation_audit_append_only()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION '审计日志只追加，禁止 % 操作（表 %）', TG_OP, TG_TABLE_NAME
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

DO $$
BEGIN
    IF to_regclass('public.evaluation_audit_log') IS NOT NULL
       AND NOT EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_eval_audit_log_append_only') THEN
        CREATE TRIGGER trg_eval_audit_log_append_only
            BEFORE UPDATE OR DELETE ON evaluation_audit_log
            FOR EACH ROW EXECUTE FUNCTION evaluation_audit_append_only();
    END IF;

    IF to_regclass('public.evaluation_audit_access_log') IS NOT NULL
       AND NOT EXISTS (SELECT 1 FROM pg_trigger WHERE tgname = 'trg_eval_audit_access_log_append_only') THEN
        CREATE TRIGGER trg_eval_audit_access_log_append_only
            BEFORE UPDATE OR DELETE ON evaluation_audit_access_log
            FOR EACH ROW EXECUTE FUNCTION evaluation_audit_append_only();
    END IF;
END;
$$;

-- 检索常用索引（Hibernate 已建同名索引时跳过，避免重复）。
CREATE INDEX IF NOT EXISTS idx_eval_audit_log_time ON evaluation_audit_log (occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_eval_audit_log_actor ON evaluation_audit_log (actor_account);
CREATE INDEX IF NOT EXISTS idx_eval_audit_log_object ON evaluation_audit_log (object_type, object_id);
CREATE INDEX IF NOT EXISTS idx_eval_audit_log_year ON evaluation_audit_log (academic_year);
CREATE INDEX IF NOT EXISTS idx_eval_audit_access_time ON evaluation_audit_access_log (occurred_at DESC);

COMMENT ON TABLE evaluation_audit_log IS '综测结构化审计日志：只追加，不更新，不删除；按学年留存不少于5年';
COMMENT ON TABLE evaluation_audit_access_log IS '审计日志访问留痕：检索、查看、导出均单独追加';
