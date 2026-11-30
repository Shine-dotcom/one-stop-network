package com.example.one_stop_network.evaluation.domain;

/**
 * 申报审核状态。
 *
 * 流转链路：待审核 → 审核中 → 通过 / 驳回 / 退回补充 / 重复申报 / 标记无效；
 * 学生撤回或管理员删除时写入 WITHDRAW 流转并软删除申报行，数据与审计保留。
 * 已通过条目可被复议改判，历史状态只追加流转记录，不覆盖。
 */
public enum ReviewStatus {
    PENDING("待审核"),
    IN_REVIEW("审核中"),
    APPROVED("已通过"),
    REJECTED("已驳回"),
    RETURNED("退回补充"),
    DUPLICATE("重复申报"),
    INVALID("已标记无效");

    private final String label;

    ReviewStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
