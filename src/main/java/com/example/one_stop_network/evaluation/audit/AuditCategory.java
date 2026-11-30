package com.example.one_stop_network.evaluation.audit;

/** 审计日志一级分类，与操作类型分开存储，便于按范围检索和导出。 */
public enum AuditCategory {
    REVIEW("审核"),
    DELETE("删除"),
    UPDATE("修改"),
    CREATE("新增"),
    EXPORT("导出"),
    ACCESS("日志访问"),
    OTHER("其他");

    private final String label;

    AuditCategory(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
