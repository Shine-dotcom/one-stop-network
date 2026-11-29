package com.example.one_stop_network.news.dto;

import com.example.one_stop_network.news.entity.NewsReviewRecord;
import com.example.one_stop_network.news.enums.ReviewAction;
import com.example.one_stop_network.news.enums.ReviewLevel;

import java.time.Instant;

/** 审核记录视图：某条新闻逐级审核的留痕 */
public record ReviewRecordView(
        Long id,
        ReviewLevel level,
        String levelLabel,
        Long reviewerId,
        String reviewerName,
        ReviewAction action,
        String actionLabel,
        String comment,
        Instant createdAt
) {
    public static ReviewRecordView from(NewsReviewRecord r) {
        return new ReviewRecordView(
                r.getId(),
                r.getLevel(),
                r.getLevel().getLabel(),
                r.getReviewerId(),
                r.getReviewerName(),
                r.getAction(),
                r.getAction().getLabel(),
                r.getComment(),
                r.getCreatedAt()
        );
    }
}
