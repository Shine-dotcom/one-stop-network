package com.example.one_stop_network.survey.enums;

/** 答卷日志动作：草稿保存、正式提交、管理员撤回，全部留痕。 */
public enum ResponseLogAction {

    /** 学生保存草稿（每次保存都记一条，含覆盖旧草稿）。 */
    SAVE_DRAFT("保存草稿"),
    /** 学生正式提交（含撤回后重填的再次提交）。 */
    SUBMIT("提交"),
    /** 管理员撤回。 */
    WITHDRAW("撤回");

    private final String label;

    ResponseLogAction(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
