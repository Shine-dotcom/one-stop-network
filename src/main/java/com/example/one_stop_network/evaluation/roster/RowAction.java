package com.example.one_stop_network.evaluation.roster;

/** 单行的处理结论：新增、更新、跳过或校验失败。 */
public enum RowAction {
    NEW("新增"),
    UPDATE("更新"),
    SKIP("跳过"),
    ERROR("校验失败");

    private final String label;

    RowAction(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
