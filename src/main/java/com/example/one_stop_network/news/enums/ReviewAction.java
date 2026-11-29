package com.example.one_stop_network.news.enums;

/** 审核动作：通过（进入上一级）或打回（回到作者手中） */
public enum ReviewAction {
    APPROVE("通过"),
    REJECT("打回");

    private final String label;

    ReviewAction(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
