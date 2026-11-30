package com.example.one_stop_network.news.dto;

import java.util.List;

/**
 * 新建新闻（保存为草稿）请求。
 * 草稿状态下全部字段可自由编辑，发布后全部锁定。
 *
 * fileIds：本次保存保留的附件 ID（正文图片由 content 中引用的文件自动绑定）。
 */
public record NewsCreateRequest(
        String title,
        String summary,
        String content,
        String coverImageUrl,
        String imageUrls,
        Long columnId,
        List<Long> fileIds
) {
}
