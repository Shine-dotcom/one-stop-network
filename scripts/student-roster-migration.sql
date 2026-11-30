-- 学生名单导入（模块四）历史库升级脚本
--
-- 应用启动时 Hibernate(update) 会自动补建 student_org_unit / student_import_batch /
-- student_import_row / student_role 四张新表，并为 evaluation_student 补列；
-- 这里给出等价的幂等 SQL，便于生产环境先人工执行、避免启动期 DDL 与 NOT NULL 冲突。
--
-- 使用方式：psql -U one_stop -d one_stop_network -f scripts/student-roster-migration.sql

-- 1. 学生档案补充字段（学院/专业/性别/入学年份/电话/在册状态/名单来源）
ALTER TABLE evaluation_student ADD COLUMN IF NOT EXISTS college varchar(128);
ALTER TABLE evaluation_student ADD COLUMN IF NOT EXISTS major varchar(128);
ALTER TABLE evaluation_student ADD COLUMN IF NOT EXISTS gender varchar(8);
ALTER TABLE evaluation_student ADD COLUMN IF NOT EXISTS enrollment_year integer;
ALTER TABLE evaluation_student ADD COLUMN IF NOT EXISTS phone varchar(32);
ALTER TABLE evaluation_student ADD COLUMN IF NOT EXISTS roster_active boolean NOT NULL DEFAULT true;
ALTER TABLE evaluation_student ADD COLUMN IF NOT EXISTS roster_removed_at timestamp(6) with time zone;
ALTER TABLE evaluation_student ADD COLUMN IF NOT EXISTS import_batch_id bigint;

-- 历史数据默认在册
UPDATE evaluation_student SET roster_active = true WHERE roster_active IS NULL;

-- 1.1 初始密码与强制改密：导入/新建账号带 must_change_password，首次登录必须修改
ALTER TABLE app_user ADD COLUMN IF NOT EXISTS must_change_password boolean NOT NULL DEFAULT false;
ALTER TABLE app_user ADD COLUMN IF NOT EXISTS password_changed_at timestamp(6) with time zone;
UPDATE app_user SET must_change_password = false WHERE must_change_password IS NULL;

-- 2. 学院-专业-班级字典
CREATE TABLE IF NOT EXISTS student_org_unit (
    id bigserial PRIMARY KEY,
    college varchar(128) NOT NULL,
    major varchar(128) NOT NULL,
    class_name varchar(128) NOT NULL,
    enabled boolean NOT NULL DEFAULT true,
    created_at timestamp(6) with time zone NOT NULL DEFAULT now(),
    created_by varchar(64),
    CONSTRAINT uk_student_org_unit_triple UNIQUE (college, major, class_name)
);

-- 3. 导入批次
CREATE TABLE IF NOT EXISTS student_import_batch (
    id bigserial PRIMARY KEY,
    original_filename varchar(255) NOT NULL,
    file_sha256 varchar(64) NOT NULL,
    file_size bigint NOT NULL,
    stored_path varchar(512),
    mode varchar(16) NOT NULL,
    duplicate_policy varchar(16) NOT NULL,
    status varchar(16) NOT NULL,
    total_rows integer NOT NULL DEFAULT 0,
    new_rows integer NOT NULL DEFAULT 0,
    update_rows integer NOT NULL DEFAULT 0,
    skip_rows integer NOT NULL DEFAULT 0,
    error_rows integer NOT NULL DEFAULT 0,
    remove_rows integer NOT NULL DEFAULT 0,
    created_rows integer NOT NULL DEFAULT 0,
    updated_rows integer NOT NULL DEFAULT 0,
    skipped_rows integer NOT NULL DEFAULT 0,
    removed_rows integer NOT NULL DEFAULT 0,
    error_summary varchar(4000),
    note varchar(1000),
    uploaded_by bigint,
    uploaded_by_name varchar(64),
    created_at timestamp(6) with time zone NOT NULL DEFAULT now(),
    confirmed_at timestamp(6) with time zone,
    confirmed_by bigint
);

-- 4. 逐行明细（错误明细长期留存，不提供下载）
CREATE TABLE IF NOT EXISTS student_import_row (
    id bigserial PRIMARY KEY,
    batch_id bigint NOT NULL,
    row_number integer NOT NULL,
    student_number varchar(32),
    student_name varchar(64),
    gender varchar(8),
    college varchar(128),
    major varchar(128),
    class_name varchar(128),
    enrollment_year varchar(8),
    phone varchar(32),
    action varchar(16) NOT NULL,
    error varchar(500),
    matched_student_id bigint,
    matched_user_id bigint
);
CREATE INDEX IF NOT EXISTS idx_student_import_row_batch ON student_import_row (batch_id);

-- 5. 学生角色（导入即创建，默认普通学生）
CREATE TABLE IF NOT EXISTS student_role (
    id bigserial PRIMARY KEY,
    student_id bigint NOT NULL,
    student_number varchar(64) NOT NULL,
    role_code varchar(32) NOT NULL,
    role_level integer NOT NULL,
    authorities varchar(255) NOT NULL,
    enabled boolean NOT NULL DEFAULT true,
    remark varchar(500),
    created_at timestamp(6) with time zone NOT NULL DEFAULT now(),
    updated_at timestamp(6) with time zone NOT NULL DEFAULT now(),
    updated_by bigint,
    updated_by_name varchar(64),
    CONSTRAINT uk_student_role_student UNIQUE (student_id)
);

-- 6. 为历史学生补建默认角色（幂等）
INSERT INTO student_role (student_id, student_number, role_code, role_level, authorities, enabled, remark, updated_by_name)
SELECT s.id, s.student_number, 'STUDENT', 1, 'ROLE_STUDENT', true, '历史学生档案补建默认角色', '系统'
FROM evaluation_student s
WHERE NOT EXISTS (SELECT 1 FROM student_role r WHERE r.student_id = s.id);

-- 7. 审计日志对象类型检查约束：追加“学生导入批次”
--    历史库的 evaluation_audit_log_object_type_check 是枚举白名单，新增 STUDENT_IMPORT 前必须放宽，
--    否则导入确认会因约束冲突整笔回滚（Hibernate update 不会修改已有 check 约束）。
ALTER TABLE evaluation_audit_log DROP CONSTRAINT IF EXISTS evaluation_audit_log_object_type_check;
ALTER TABLE evaluation_audit_log ADD CONSTRAINT evaluation_audit_log_object_type_check
    CHECK (object_type IN ('SUBMISSION', 'MATERIAL', 'PERIOD', 'STUDENT', 'SCORE', 'GRADE_IMPORT',
                           'STUDENT_IMPORT', 'TEACHER', 'TEACHER_IMPORT',
                           'WATERMARK_STYLE', 'USER_ROLE', 'CALCULATION_TASK', 'AUDIT_LOG'));

-- 8. 师生档案 · 教师部分：教师档案、教师导入批次与逐行明细
CREATE TABLE IF NOT EXISTS teacher_profile (
    id bigserial PRIMARY KEY,
    user_id bigint NOT NULL,
    employee_no varchar(32) NOT NULL,
    name varchar(64) NOT NULL,
    gender varchar(8),
    college varchar(128),
    title varchar(64),
    "position" varchar(64),
    phone varchar(32),
    email varchar(128),
    roster_active boolean NOT NULL DEFAULT true,
    roster_removed_at timestamp(6) with time zone,
    import_batch_id bigint,
    created_at timestamp(6) with time zone NOT NULL DEFAULT now(),
    updated_at timestamp(6) with time zone NOT NULL DEFAULT now(),
    CONSTRAINT uk_teacher_profile_user UNIQUE (user_id)
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_teacher_profile_employee_no ON teacher_profile (employee_no);

CREATE TABLE IF NOT EXISTS teacher_import_batch (
    id bigserial PRIMARY KEY,
    original_filename varchar(255) NOT NULL,
    file_sha256 varchar(64) NOT NULL,
    file_size bigint NOT NULL,
    stored_path varchar(512),
    mode varchar(16) NOT NULL,
    duplicate_policy varchar(16) NOT NULL,
    status varchar(16) NOT NULL,
    total_rows integer NOT NULL DEFAULT 0,
    new_rows integer NOT NULL DEFAULT 0,
    update_rows integer NOT NULL DEFAULT 0,
    skip_rows integer NOT NULL DEFAULT 0,
    error_rows integer NOT NULL DEFAULT 0,
    remove_rows integer NOT NULL DEFAULT 0,
    created_rows integer NOT NULL DEFAULT 0,
    updated_rows integer NOT NULL DEFAULT 0,
    skipped_rows integer NOT NULL DEFAULT 0,
    removed_rows integer NOT NULL DEFAULT 0,
    error_summary varchar(4000),
    note varchar(1000),
    uploaded_by bigint,
    uploaded_by_name varchar(64),
    created_at timestamp(6) with time zone NOT NULL DEFAULT now(),
    confirmed_at timestamp(6) with time zone,
    confirmed_by bigint
);

CREATE TABLE IF NOT EXISTS teacher_import_row (
    id bigserial PRIMARY KEY,
    batch_id bigint NOT NULL,
    row_number integer NOT NULL,
    employee_no varchar(32),
    name varchar(64),
    gender varchar(8),
    college varchar(128),
    title varchar(64),
    "position" varchar(64),
    phone varchar(32),
    email varchar(128),
    action varchar(16) NOT NULL,
    error varchar(500),
    matched_teacher_id bigint,
    matched_user_id bigint
);
CREATE INDEX IF NOT EXISTS idx_teacher_import_row_batch ON teacher_import_row (batch_id);

-- 9. 为历史教师账号（已有 ROLE_TEACHER 但无教师档案）补建档案，工号默认取账号名
INSERT INTO teacher_profile (user_id, employee_no, name, roster_active)
SELECT u.id, u.username, u.display_name, u.enabled
FROM app_user u
WHERE u.authorities LIKE '%ROLE_TEACHER%'
  AND NOT EXISTS (SELECT 1 FROM teacher_profile t WHERE t.user_id = u.id)
  AND NOT EXISTS (SELECT 1 FROM teacher_profile t WHERE t.employee_no = u.username)
  AND NOT EXISTS (SELECT 1 FROM evaluation_student s WHERE s.user_id = u.id);

-- 10. 撤销导入：批次状态新增 ROLLED_BACK，并补充撤销字段与“导入前档案快照”
ALTER TABLE student_import_batch DROP CONSTRAINT IF EXISTS student_import_batch_status_check;
ALTER TABLE student_import_batch ADD CONSTRAINT student_import_batch_status_check
    CHECK (status IN ('PARSED', 'CONFIRMED', 'CANCELLED', 'ROLLED_BACK'));
ALTER TABLE teacher_import_batch DROP CONSTRAINT IF EXISTS teacher_import_batch_status_check;
ALTER TABLE teacher_import_batch ADD CONSTRAINT teacher_import_batch_status_check
    CHECK (status IN ('PARSED', 'CONFIRMED', 'CANCELLED', 'ROLLED_BACK'));

ALTER TABLE student_import_batch ADD COLUMN IF NOT EXISTS rolled_back_at timestamp(6) with time zone;
ALTER TABLE student_import_batch ADD COLUMN IF NOT EXISTS rolled_back_by bigint;
ALTER TABLE student_import_batch ADD COLUMN IF NOT EXISTS rolled_back_by_name varchar(64);
ALTER TABLE student_import_batch ADD COLUMN IF NOT EXISTS rollback_reason varchar(1000);
ALTER TABLE student_import_batch ADD COLUMN IF NOT EXISTS rolled_back_created_rows integer NOT NULL DEFAULT 0;
ALTER TABLE student_import_batch ADD COLUMN IF NOT EXISTS rolled_back_updated_rows integer NOT NULL DEFAULT 0;
ALTER TABLE student_import_batch ADD COLUMN IF NOT EXISTS rolled_back_removed_rows integer NOT NULL DEFAULT 0;

ALTER TABLE teacher_import_batch ADD COLUMN IF NOT EXISTS rolled_back_at timestamp(6) with time zone;
ALTER TABLE teacher_import_batch ADD COLUMN IF NOT EXISTS rolled_back_by bigint;
ALTER TABLE teacher_import_batch ADD COLUMN IF NOT EXISTS rolled_back_by_name varchar(64);
ALTER TABLE teacher_import_batch ADD COLUMN IF NOT EXISTS rollback_reason varchar(1000);
ALTER TABLE teacher_import_batch ADD COLUMN IF NOT EXISTS rolled_back_created_rows integer NOT NULL DEFAULT 0;
ALTER TABLE teacher_import_batch ADD COLUMN IF NOT EXISTS rolled_back_updated_rows integer NOT NULL DEFAULT 0;
ALTER TABLE teacher_import_batch ADD COLUMN IF NOT EXISTS rolled_back_removed_rows integer NOT NULL DEFAULT 0;

ALTER TABLE student_import_row ADD COLUMN IF NOT EXISTS old_student_name varchar(64);
ALTER TABLE student_import_row ADD COLUMN IF NOT EXISTS old_college varchar(128);
ALTER TABLE student_import_row ADD COLUMN IF NOT EXISTS old_major varchar(128);
ALTER TABLE student_import_row ADD COLUMN IF NOT EXISTS old_gender varchar(8);
ALTER TABLE student_import_row ADD COLUMN IF NOT EXISTS old_enrollment_year integer;
ALTER TABLE student_import_row ADD COLUMN IF NOT EXISTS old_phone varchar(32);
ALTER TABLE student_import_row ADD COLUMN IF NOT EXISTS old_class_name varchar(128);

ALTER TABLE teacher_import_row ADD COLUMN IF NOT EXISTS old_name varchar(64);
ALTER TABLE teacher_import_row ADD COLUMN IF NOT EXISTS old_gender varchar(8);
ALTER TABLE teacher_import_row ADD COLUMN IF NOT EXISTS old_college varchar(128);
ALTER TABLE teacher_import_row ADD COLUMN IF NOT EXISTS old_title varchar(64);
ALTER TABLE teacher_import_row ADD COLUMN IF NOT EXISTS old_position varchar(64);
ALTER TABLE teacher_import_row ADD COLUMN IF NOT EXISTS old_phone varchar(32);
ALTER TABLE teacher_import_row ADD COLUMN IF NOT EXISTS old_email varchar(128);


