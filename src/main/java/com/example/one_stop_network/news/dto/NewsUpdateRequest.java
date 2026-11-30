package com.example.one_stop_network.news.dto;

import java.util.List;

/**
 * 修改新闻请求（全部内容字段）。
 * 规则：仅草稿/被打回可改；已发布全部锁定，后端拒绝修改；
 * 审核中锁定，需先撤回。调整已发布内容唯一途径：删除后重新发布新新闻。
 *
 * fileIds：本次保存保留的附件 ID；为 null 表示不改变现有附件。
 */
public record NewsUpdateRequest(
        String title,
        String summary,
        String content,
        String coverImageUrl,
        String imageUrls,
        Long columnId,
        List<Long> fileIds
) {
}
