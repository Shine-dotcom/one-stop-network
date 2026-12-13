package com.example.one_stop_network.evaluation.audit;

/**
 * 审计操作类型。枚举集中维护中文名称、分类与默认对象类型，
 * 写入日志时保存枚举名，查询接口按枚举名精确筛选。
 */
public enum AuditOperation {
    REVIEW_STARTED("开始审核", AuditCategory.REVIEW, AuditObjectType.SUBMISSION),
    REVIEW_APPROVED("审核通过", AuditCategory.REVIEW, AuditObjectType.SUBMISSION),
    REVIEW_REJECTED("审核驳回", AuditCategory.REVIEW, AuditObjectType.SUBMISSION),
    REVIEW_RETURNED("退回补充", AuditCategory.REVIEW, AuditObjectType.SUBMISSION),
    REVIEW_DUPLICATE("标记重复申报", AuditCategory.REVIEW, AuditObjectType.SUBMISSION),
    REVIEW_INVALID("标记无效", AuditCategory.REVIEW, AuditObjectType.SUBMISSION),
    REVIEW_WITHDRAWN("撤回审核", AuditCategory.REVIEW, AuditObjectType.SUBMISSION),
    REVIEW_RECONSIDERED("复议改判", AuditCategory.REVIEW, AuditObjectType.SUBMISSION),
    /** 任课老师/班主任把申报材料推送（转办）给辅导员或校领导处理。 */
    SUBMISSION_PUSHED("推送审核材料", AuditCategory.UPDATE, AuditObjectType.SUBMISSION),

    DELETE_SUBMISSION("删除申报", AuditCategory.DELETE, AuditObjectType.SUBMISSION),
    DELETE_MATERIAL("删除材料", AuditCategory.DELETE, AuditObjectType.MATERIAL),
    DELETE_GRADE_IMPORT("删除成绩导入批次", AuditCategory.DELETE, AuditObjectType.GRADE_IMPORT),

    UPDATE_SUBMISSION("修改申报内容", AuditCategory.UPDATE, AuditObjectType.SUBMISSION),
    UPDATE_STUDENT("修改学生档案", AuditCategory.UPDATE, AuditObjectType.STUDENT),
    UPDATE_PERIOD("修改申报周期设置", AuditCategory.UPDATE, AuditObjectType.PERIOD),
    UPDATE_SCORE("更正分数", AuditCategory.UPDATE, AuditObjectType.SCORE),
    UPDATE_STATUS("调整审核状态", AuditCategory.UPDATE, AuditObjectType.SUBMISSION),
    UPDATE_ROLE("修改角色权限", AuditCategory.UPDATE, AuditObjectType.USER_ROLE),
    UPDATE_WATERMARK_STYLE("修改水印样式", AuditCategory.UPDATE, AuditObjectType.WATERMARK_STYLE),
    /** 毕业冻结：账号立即失去申报资格，冻结前在途申报继续审核。 */
    STUDENT_FROZEN("冻结学生账号", AuditCategory.UPDATE, AuditObjectType.STUDENT),
    /** 管理员手动解冻（延期毕业、复学等），必须备注原因。 */
    STUDENT_UNFROZEN("解冻学生账号", AuditCategory.UPDATE, AuditObjectType.STUDENT),
    /** 全量覆盖导入时，未出现在新名单中的学生被移出在册（保留成绩与历史申报）。 */
    STUDENT_ROSTER_REMOVED("名单外移出学生", AuditCategory.UPDATE, AuditObjectType.STUDENT),

    CREATE_STUDENT("新增学生档案", AuditCategory.CREATE, AuditObjectType.STUDENT),
    /** 学生名单导入确认入库：操作人、时间、文件名、行数、成功/失败条数与处理模式一并留痕。 */
    STUDENT_IMPORTED("导入学生名单", AuditCategory.CREATE, AuditObjectType.STUDENT_IMPORT),
    STUDENT_IMPORT_CANCELLED("取消学生导入", AuditCategory.DELETE, AuditObjectType.STUDENT_IMPORT),

    /** 师生档案的教师部分：新增/编辑/停用/导入，与新增学生档案同等级留痕。 */
    CREATE_TEACHER("新增教师档案", AuditCategory.CREATE, AuditObjectType.TEACHER),
    UPDATE_TEACHER("修改教师档案", AuditCategory.UPDATE, AuditObjectType.TEACHER),
    /** 教师账号角色（普通老师 / 辅导员）调整：同步账号权限，必须留痕。 */
    TEACHER_ROLE_CHANGED("修改教师角色", AuditCategory.UPDATE, AuditObjectType.TEACHER),
    TEACHER_DISABLED("停用教师账号", AuditCategory.UPDATE, AuditObjectType.TEACHER),
    TEACHER_IMPORTED("导入教师名单", AuditCategory.CREATE, AuditObjectType.TEACHER_IMPORT),
    TEACHER_ROSTER_REMOVED("名单外移出教师", AuditCategory.UPDATE, AuditObjectType.TEACHER),

    /** 管理员把账号重置为初始密码：下次登录强制修改（学生账号对象类型为 STUDENT，教师为 TEACHER）。 */
    PASSWORD_RESET("重置账号为初始密码", AuditCategory.UPDATE, AuditObjectType.USER_ROLE),

    /** 撤销导入：回滚该批次新增的账号、被更新的档案与名单外移出，保留导入与撤销两条记录。 */
    STUDENT_IMPORT_ROLLED_BACK("撤销学生导入", AuditCategory.DELETE, AuditObjectType.STUDENT_IMPORT),
    TEACHER_IMPORT_ROLLED_BACK("撤销教师导入", AuditCategory.DELETE, AuditObjectType.TEACHER_IMPORT),
    CREATE_PERIOD("创建申报周期", AuditCategory.CREATE, AuditObjectType.PERIOD),
    SUBMIT_SUBMISSION("提交申报", AuditCategory.CREATE, AuditObjectType.SUBMISSION),
    MATERIAL_UPLOADED("上传材料", AuditCategory.CREATE, AuditObjectType.MATERIAL),
    MATERIAL_OVERWRITTEN("覆盖材料", AuditCategory.UPDATE, AuditObjectType.MATERIAL),
    GRADE_IMPORTED("导入成绩批次", AuditCategory.CREATE, AuditObjectType.GRADE_IMPORT),
    GRADE_CONFIRMED("确认成绩批次", AuditCategory.UPDATE, AuditObjectType.GRADE_IMPORT),

    /** 问卷截止管理：延长截止时间、管理员提前关闭、到达截止时间自动关闭。 */
    SURVEY_DEADLINE_EXTENDED("延长问卷截止时间", AuditCategory.UPDATE, AuditObjectType.SURVEY),
    SURVEY_CLOSED_EARLY("提前关闭问卷", AuditCategory.UPDATE, AuditObjectType.SURVEY),
    SURVEY_AUTO_CLOSED("问卷到达截止时间自动关闭", AuditCategory.UPDATE, AuditObjectType.SURVEY),

    /** 问卷统计图表：查看与下载均留痕（仅创建者与管理员有权触发）。 */
    SURVEY_REPORT_VIEWED("查看问卷统计图表", AuditCategory.ACCESS, AuditObjectType.SURVEY),
    SURVEY_REPORT_EXPORTED("导出问卷统计图表", AuditCategory.EXPORT, AuditObjectType.SURVEY),

    AUDIT_LOG_QUERY("检索审计日志", AuditCategory.ACCESS, AuditObjectType.AUDIT_LOG),
    AUDIT_LOG_VIEW("查看审计日志明细", AuditCategory.ACCESS, AuditObjectType.AUDIT_LOG),
    AUDIT_LOG_ARCHIVE_SUMMARY("查看审计学年归档", AuditCategory.ACCESS, AuditObjectType.AUDIT_LOG),
    AUDIT_LOG_ACCESS_QUERY("查看日志访问留痕", AuditCategory.ACCESS, AuditObjectType.AUDIT_LOG),
    AUDIT_LOG_EXPORT("导出审计日志", AuditCategory.EXPORT, AuditObjectType.AUDIT_LOG);

    private final String label;
    private final AuditCategory category;
    private final AuditObjectType objectType;

    AuditOperation(String label, AuditCategory category, AuditObjectType objectType) {
        this.label = label;
        this.category = category;
        this.objectType = objectType;
    }

    public String getLabel() {
        return label;
    }

    public AuditCategory getCategory() {
        return category;
    }

    public AuditObjectType getObjectType() {
        return objectType;
    }
}
