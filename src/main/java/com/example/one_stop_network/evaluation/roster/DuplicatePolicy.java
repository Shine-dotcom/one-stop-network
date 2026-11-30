package com.example.one_stop_network.evaluation.roster;

/** 学号已存在时的处理策略：默认跳过，可选更新班级/联系方式等档案信息。 */
public enum DuplicatePolicy {
    /** 跳过已存在学号，只在结果中提示。 */
    SKIP("跳过已存在学生"),
    /** 更新已有学生的班级、学院、专业、联系方式等档案字段；不触碰成绩与历史申报。 */
    UPDATE("更新已有学生档案信息");

    private final String label;

    DuplicatePolicy(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public static DuplicatePolicy parse(String value) {
        if (value == null || value.isBlank()) return SKIP;
        try {
            return DuplicatePolicy.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw com.example.one_stop_network.common.exception.BizException
                    .badRequest("未知的重复学号策略：" + value + "，仅支持 SKIP 或 UPDATE");
        }
    }
}
