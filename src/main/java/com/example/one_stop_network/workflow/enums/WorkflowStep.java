package com.example.one_stop_network.workflow.enums;

/**
 * 工作流步骤定义（仅骨架，不填具体内容）：
 * 1. 计算平均绩点
 * 2. 提醒辅导员打开审核通道
 * 3. 审核提交结束后辅导员手动更改数据
 * 4. 辅导员手动上传更新工作流数据
 */
public enum WorkflowStep {
    STEP_1_GPA_CALCULATION(1, "计算平均绩点"),
    STEP_2_NOTIFY_AUDIT_OPEN(2, "提醒辅导员打开审核通道"),
    STEP_3_MANUAL_DATA_CORRECTION(3, "审核提交结束后辅导员手动更改数据"),
    STEP_4_MANUAL_DATA_UPLOAD(4, "辅导员手动上传更新工作流数据");

    private final int order;
    private final String label;

    WorkflowStep(int order, String label) {
        this.order = order;
        this.label = label;
    }

    public int getOrder() { return order; }
    public String getLabel() { return label; }

    /** 返回下一步；最后一步返回 null 表示流程结束。 */
    public WorkflowStep next() {
        WorkflowStep[] steps = values();
        int idx = ordinal();
        return idx + 1 < steps.length ? steps[idx + 1] : null;
    }
}
