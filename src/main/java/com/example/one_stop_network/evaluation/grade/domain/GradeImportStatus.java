package com.example.one_stop_network.evaluation.grade.domain;

/** 成绩导入批次状态：PARSED 已解析待确认，CONFIRMED 已确认可参与后续周期，FAILED 解析失败。 */
public enum GradeImportStatus {
    PARSED,
    CONFIRMED,
    FAILED
}
