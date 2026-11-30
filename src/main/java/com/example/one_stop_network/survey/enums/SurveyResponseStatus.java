package com.example.one_stop_network.survey.enums;

/**
 * 答卷状态。
 *
 * <p>一份问卷对一名学生始终只有一行答卷（学号唯一），状态在此基础上流转：</p>
 * <pre>
 *   DRAFT（暂存草稿，可反复保存）
 *     └─ 正式提交 → SUBMITTED（定稿，学生不能再改，也不能再提交）
 *                     └─ 管理员撤回 → WITHDRAWN（保留撤回痕迹，学生可重填）
 *                                       └─ 重新保存/提交 → DRAFT / SUBMITTED
 * </pre>
 */
public enum SurveyResponseStatus {

    /** 草稿：学生可反复保存，不校验必填。 */
    DRAFT("草稿"),
    /** 已提交：定稿，学生侧不可再改；管理员撤回前一直锁定。 */
    SUBMITTED("已提交"),
    /** 已撤回：管理员撤回后学生可以重填，再次保存草稿或提交时沿用同一行。 */
    WITHDRAWN("已撤回");

    private final String label;

    SurveyResponseStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
