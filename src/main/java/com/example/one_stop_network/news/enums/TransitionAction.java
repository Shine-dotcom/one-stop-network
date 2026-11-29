package com.example.one_stop_network.news.enums;

/**
 * 流转动作（审计日志用）：每一次状态流转都会写入一条 NewsTransitionLog。
 */
public enum TransitionAction {
    CREATE("新建草稿"),
    EDIT("编辑内容"),
    SUBMIT("提交审核"),
    WITHDRAW("撤回审核"),
    CLAIM("认领审核"),
    APPROVE_LEVEL("本级审核通过"),
    REJECT("驳回（被打回）"),
    APPROVED_ALL("各级审核全部通过"),
    PUBLISH("发布"),
    AUTO_REJECT("超时未审核自动打回"),
    DELETE("删除");

    private final String label;

    TransitionAction(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
