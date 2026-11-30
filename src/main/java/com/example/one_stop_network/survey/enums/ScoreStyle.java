package com.example.one_stop_network.survey.enums;

/**
 * 打分题的呈现方式：星级、滑块、数字输入。
 * 同一种题型的不同外观，数据都落在 SurveyAnswer.scoreValue。
 */
public enum ScoreStyle {
    STAR("星级"),
    SLIDER("滑块"),
    NUMBER("数字输入");

    private final String label;

    ScoreStyle(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
