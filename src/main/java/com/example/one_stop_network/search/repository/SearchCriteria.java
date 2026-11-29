package com.example.one_stop_network.search.repository;

import com.example.one_stop_network.news.enums.NewsStatus;
import com.example.one_stop_network.search.enums.SearchSort;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * 全局检索的查询条件（由 Service 根据当前账号权限计算后传入）。
 *
 * @param terms           关键词（已拆分，多个词之间为「与」关系）
 * @param from            发布时间起（含）
 * @param to              发布时间止（含）
 * @param columnId        栏目
 * @param publisher       发文部门 / 来源（模糊）
 * @param visibleStatuses 当前账号可见的状态集合
 * @param ownUserId       普通用户本人 ID：可见「已发布 + 本人未发布」，null 表示不放开本人内容
 * @param requestedStatus 用户显式选择的状态（可为 null）
 */
public record SearchCriteria(
        List<String> terms,
        Instant from,
        Instant to,
        Long columnId,
        String publisher,
        Set<NewsStatus> visibleStatuses,
        Long ownUserId,
        NewsStatus requestedStatus,
        SearchSort sort,
        int page,
        int size
) {
}
