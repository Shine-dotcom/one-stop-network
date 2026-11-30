package com.example.one_stop_network.evaluation.roster;

/** 导入模式：增量（默认）或全量覆盖（需二次确认）。 */
public enum ImportMode {
    /** 只新增与更新，名单外学生不受影响。 */
    INCREMENTAL("增量导入"),
    /** 文件即为完整名单：名单外学生被移出在册（保留成绩与历史申报）。 */
    FULL("全量覆盖");

    private final String label;

    ImportMode(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public static ImportMode parse(String value) {
        if (value == null || value.isBlank()) return INCREMENTAL;
        try {
            return ImportMode.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw com.example.one_stop_network.common.exception.BizException
                    .badRequest("未知的导入模式：" + value + "，仅支持 INCREMENTAL 或 FULL");
        }
    }
}
