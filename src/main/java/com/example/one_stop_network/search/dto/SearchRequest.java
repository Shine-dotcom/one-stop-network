package com.example.one_stop_network.search.dto;

import java.time.LocalDate;

/**
 * 全局检索请求参数。
 *
 * @param keyword   关键词（标题/摘要/正文/发文部门模糊匹配，空格分隔多词为「与」）
 * @param range     快捷区间：7d / 30d / custom / 空
 * @param from      起始日期（含）
 * @param to        截止日期（含）
 * @param columnId  栏目
 * @param publisher 发文部门 / 来源
 * @param status    公告状态（字符串，服务层校验；仅后台管理端生效）
 * @param sort      排序：publish_desc / publish_asc / relevance
 */
public record SearchRequest(
        String keyword,
        String range,
        LocalDate from,
        LocalDate to,
        Long columnId,
        String publisher,
        String status,
        String sort,
        int page,
        int size
) {
}
