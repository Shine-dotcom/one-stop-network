package com.example.one_stop_network.search.dto;

import com.example.one_stop_network.search.enums.SearchSort;

import java.util.List;

/**
 * 全局检索分页结果。
 *
 * scope 说明当前账号的可见范围，前端据此提示：
 * - ADMIN_ALL：管理员，可见全部状态；
 * - VISIBLE_TO_ME：已登录普通用户，已发布 + 本人未发布内容；
 * - PUBLIC_ONLY：未登录，仅已发布内容。
 */
public record SearchPageView(
        String keyword,
        List<String> terms,
        String sort,
        String sortLabel,
        String scope,
        long total,
        int page,
        int size,
        int totalPages,
        long tookMs,
        List<SearchHitView> items
) {

    public static SearchPageView of(String keyword,
                                    List<String> terms,
                                    SearchSort sort,
                                    String scope,
                                    long total,
                                    int page,
                                    int size,
                                    long tookMs,
                                    List<SearchHitView> items) {
        int totalPages = size <= 0 ? 0 : (int) ((total + size - 1) / size);
        return new SearchPageView(keyword, terms, sort.getCode(), sort.getLabel(), scope,
                total, page, size, totalPages, tookMs, items);
    }
}
