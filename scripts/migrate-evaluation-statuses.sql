-- 扩展申报审核状态：待审核、审核中、通过、驳回、退回补充、重复申报、标记无效。
-- 开发库由 Hibernate 自动建表后用本脚本补齐；生产环境应在受控迁移中执行。
ALTER TABLE evaluation_submission DROP CONSTRAINT IF EXISTS evaluation_submission_status_check;
ALTER TABLE evaluation_submission ADD CONSTRAINT evaluation_submission_status_check
    CHECK (status IN ('PENDING', 'IN_REVIEW', 'APPROVED', 'REJECTED', 'RETURNED', 'DUPLICATE', 'INVALID'));
