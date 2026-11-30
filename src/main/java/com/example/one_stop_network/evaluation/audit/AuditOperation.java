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

    CREATE_STUDENT("新增学生档案", AuditCategory.CREATE, AuditObjectType.STUDENT),
    CREATE_PERIOD("创建申报周期", AuditCategory.CREATE, AuditObjectType.PERIOD),
    SUBMIT_SUBMISSION("提交申报", AuditCategory.CREATE, AuditObjectType.SUBMISSION),
    MATERIAL_UPLOADED("上传材料", AuditCategory.CREATE, AuditObjectType.MATERIAL),
    MATERIAL_OVERWRITTEN("覆盖材料", AuditCategory.UPDATE, AuditObjectType.MATERIAL),
    GRADE_IMPORTED("导入成绩批次", AuditCategory.CREATE, AuditObjectType.GRADE_IMPORT),
    GRADE_CONFIRMED("确认成绩批次", AuditCategory.UPDATE, AuditObjectType.GRADE_IMPORT),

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
