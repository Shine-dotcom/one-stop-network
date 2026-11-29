package com.example.one_stop_network.news.dto;

import com.example.one_stop_network.news.entity.NewsDeleteLog;

import java.time.LocalDateTime;

/**
 * 删除日志视图：日志独立持久化，只增不改不删。
 */
public record DeleteLogView(
        Long id,
        Long newsId,
        String newsTitle,
        Long deletedById,
        String deletedByAccount,
        String deletedByName,
        LocalDateTime deletedAt,
        String reason
) {
    public static DeleteLogView from(NewsDeleteLog l) {
        return new DeleteLogView(
                l.getId(),
                l.getNewsId(),
                l.getNewsTitle(),
                l.getDeletedById(),
                l.getDeletedByAccount(),
                l.getDeletedByName(),
                l.getDeletedAt(),
                l.getReason()
        );
    }
}
