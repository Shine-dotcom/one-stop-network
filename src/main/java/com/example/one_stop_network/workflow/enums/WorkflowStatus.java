package com.example.one_stop_network.workflow.enums;

/** 工作流实例 / 步骤状态。 */
public enum WorkflowStatus {
    PENDING,            // 待开始
    RUNNING,            // 进行中（自动步骤）
    WAITING_MANUAL,     // 等待人工操作（辅导员改数 / 上传）
    COMPLETED,          // 已完成
    FAILED              // 失败
}
