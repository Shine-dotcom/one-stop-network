package com.example.one_stop_network.search.enums;

/**
 * 全局检索排序方式。
 *
 * - PUBLISH_DESC：按发布时间倒序（默认，最新在前）；
 * - PUBLISH_ASC：按发布时间正序；
 * - RELEVANCE：相关度优先（标题命中 → 摘要命中 → 正文/发文部门命中），同档按发布时间倒序。
 */
public enum SearchSort {

    PUBLISH_DESC("publish_desc", "发布时间（新→旧）"),
    PUBLISH_ASC("publish_asc", "发布时间（旧→新）"),
    RELEVANCE("relevance", "相关度");

    private final String code;
    private final String label;

    SearchSort(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    /** 解析排序参数，非法值回落到发布时间倒序 */
    public static SearchSort from(String code) {
        if (code != null) {
            for (SearchSort s : values()) {
                if (s.code.equalsIgnoreCase(code.trim())) {
                    return s;
                }
            }
        }
        return PUBLISH_DESC;
    }
}
