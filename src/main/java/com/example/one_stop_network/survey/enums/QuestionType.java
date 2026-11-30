package com.example.one_stop_network.survey.enums;

/**
 * 题型：单选、多选、填空、打分、文件上传。
 */
public enum QuestionType {
    SINGLE_CHOICE("单选"),
    MULTI_CHOICE("多选"),
    TEXT("填空"),
    SCORE("打分"),
    FILE("文件上传");

    private final String label;

    QuestionType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
