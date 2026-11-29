package com.example.one_stop_network.search.dto;

import java.util.List;

/**
 * 全局检索筛选项（一次拉取，前端渲染为下拉框/快捷区间）：
 * - columns：全部启用栏目（对应「发布栏目」维度）；
 * - publishers：已发布公告里出现过的发文部门/发布人快照；
 * - statuses：公告状态（仅管理员可用，普通用户只有已发布）；
 * - sorts：排序方式；
 * - pageSizes：可选每页条数。
 */
public record SearchOptionsView(
        String scope,
        List<ColumnOption> columns,
        List<String> publishers,
        List<StatusOption> statuses,
        List<SortOption> sorts,
        List<Integer> pageSizes
) {

    public record ColumnOption(Long id, String name) {
    }

    public record StatusOption(String value, String label) {
    }

    public record SortOption(String value, String label) {
    }
}
