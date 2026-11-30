package com.example.one_stop_network.evaluation.roster;

/** 学生导入批次状态：解析待确认 → 已确认入库；未确认批次可取消，已入库批次可撤销。 */
public enum StudentImportStatus {
    PARSED("待确认"),
    CONFIRMED("已入库"),
    CANCELLED("已取消"),
    /** 已撤销入库：本批次新增的账号被删除，被更新的档案恢复原值，被移出的恢复在册。 */
    ROLLED_BACK("已撤销");

    private final String label;

    StudentImportStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
