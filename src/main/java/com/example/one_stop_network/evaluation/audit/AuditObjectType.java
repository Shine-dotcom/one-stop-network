package com.example.one_stop_network.evaluation.audit;

/** 审计对象类型。对象 ID 与类型联合定位被操作条目。 */
public enum AuditObjectType {
    SUBMISSION("申报"),
    MATERIAL("材料"),
    PERIOD("申报周期"),
    STUDENT("学生档案"),
    /** 师生档案中的教师部分。 */
    TEACHER("教师档案"),
    SCORE("成绩/分数"),
    GRADE_IMPORT("成绩导入批次"),
    STUDENT_IMPORT("学生导入批次"),
    TEACHER_IMPORT("教师导入批次"),
    WATERMARK_STYLE("水印样式"),
    USER_ROLE("角色权限"),
    CALCULATION_TASK("计算任务"),
    /** 问卷：截止时间调整与提前关闭等管理操作。 */
    SURVEY("问卷"),
    AUDIT_LOG("审计日志");

    private final String label;

    AuditObjectType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
