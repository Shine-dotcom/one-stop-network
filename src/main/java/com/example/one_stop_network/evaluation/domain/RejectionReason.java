package com.example.one_stop_network.evaluation.domain;

/**
 * 驳回/退回/无效的预设常见原因。
 *
 * 审核人可直接选择预设原因，并可附加文字补充；服务端把预设原因与补充说明
 * 组合成对学生可见的完整理由保存，禁止不带任何理由直接驳回。
 */
public enum RejectionReason {
    MATERIAL_UNCLEAR("材料不清晰", "证明材料模糊、缺页、遮挡或无法辨认"),
    AWARD_MISMATCH("与获奖信息不符", "申报内容与证书、获奖名单或赛事信息不一致"),
    DUPLICATE_SUBMISSION("重复申报", "同一事项重复提交，或与已有申报重复"),
    CATEGORY_LIMIT("超类别限制", "申报事项不属于该类别，或超出该类别的计分上限"),
    OTHER("其他", "其他原因，请在补充说明中写明具体依据");

    private final String label;
    private final String hint;

    RejectionReason(String label, String hint) {
        this.label = label;
        this.hint = hint;
    }

    public String getLabel() {
        return label;
    }

    public String getHint() {
        return hint;
    }
}
