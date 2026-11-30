package com.example.one_stop_network.evaluation.domain;

/**
 * 申报流转动作。每一次状态变更都会写入一条流转日志，历史只追加、不修改、不删除。
 */
public enum SubmissionTransitionAction {
    SUBMIT("提交申报"),
    RESUBMIT("修改后重新提交"),
    START_REVIEW("开始审核"),
    WITHDRAW_REVIEW("审核人撤回审核"),
    APPROVE("审核通过"),
    REJECT("驳回"),
    RETURN("退回补充"),
    MARK_DUPLICATE("标记重复申报"),
    MARK_INVALID("标记无效"),
    MATERIAL_CHANGED("材料变更重置审核"),
    WITHDRAW("学生撤回");

    private final String label;

    SubmissionTransitionAction(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
