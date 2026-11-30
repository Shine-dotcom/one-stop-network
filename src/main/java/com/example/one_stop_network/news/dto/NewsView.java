package com.example.one_stop_network.news.dto;

import com.example.one_stop_network.news.entity.News;
import com.example.one_stop_network.news.enums.NewsStatus;
import com.example.one_stop_network.news.enums.ReviewLevel;
import com.example.one_stop_network.news.file.NewsFileView;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 新闻视图。
 *
 * 对外展示只使用 displayStatus（草稿/已发布）；workflowStatus 为内部审核工作流状态，
 * 供审核端/管理端使用。展示固定携带发布人姓名与发布时间：
 * - publishTimeText：yyyy-MM-dd HH:mm（详情页）
 * - publishTimeShortText：MM-dd HH:mm（列表卡片）
 */
public record NewsView(
        Long id,
        Integer version,
        String title,
        String summary,
        String content,
        String coverImageUrl,
        String imageUrls,
        Long columnId,
        String columnName,
        NewsStatus displayStatus,
        String displayStatusLabel,
        String displayStatusColor,
        NewsStatus workflowStatus,
        String workflowStatusLabel,
        String workflowStatusColor,
        ReviewLevel currentReviewLevel,
        String currentReviewLevelLabel,
        Long authorId,
        String authorName,
        Long publisherId,
        String publisherName,
        Instant publishTime,
        String publishTimeText,
        String publishTimeShortText,
        Instant submittedAt,
        Instant reviewDeadline,
        Boolean everRejected,
        Integer rejectCount,
        String lastRejectComment,
        String claimedByName,
        boolean editable,
        boolean deletable,
        boolean canWithdraw,
        boolean canReview,
        Instant createdAt,
        Instant updatedAt,
        List<NewsFileView> attachments
) {

    private static final DateTimeFormatter FULL =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter SHORT =
            DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault());

    public static NewsView from(News n) {
        return of(n, false, false, false, false, List.of());
    }

    public static NewsView of(News n, boolean editable, boolean deletable,
                              boolean canWithdraw, boolean canReview) {
        return of(n, editable, deletable, canWithdraw, canReview, List.of());
    }

    public static NewsView of(News n, boolean editable, boolean deletable,
                              boolean canWithdraw, boolean canReview,
                              List<NewsFileView> attachments) {
        Instant publishTime = n.getPublishTime();
        return new NewsView(
                n.getId(),
                n.getVersion(),
                n.getTitle(),
                n.getSummary(),
                n.getContent(),
                n.getCoverImageUrl(),
                n.getImageUrls(),
                n.getColumn().getId(),
                n.getColumn().getName(),
                n.getStatus().displayStatus(),
                n.getStatus().displayStatus().getLabel(),
                n.getStatus().displayStatus().getColor(),
                n.getStatus(),
                n.getStatus().getLabel(),
                n.getStatus().getColor(),
                n.getCurrentReviewLevel(),
                n.getCurrentReviewLevel() == null ? null : n.getCurrentReviewLevel().getLabel(),
                n.getAuthorId(),
                n.getAuthorName(),
                n.getPublisherId(),
                n.getPublisherName(),
                publishTime,
                publishTime == null ? null : FULL.format(publishTime),
                publishTime == null ? null : SHORT.format(publishTime),
                n.getSubmittedAt(),
                n.getReviewDeadline(),
                n.getEverRejected(),
                n.getRejectCount(),
                n.getLastRejectComment(),
                n.getClaimedByName(),
                editable,
                deletable,
                canWithdraw,
                canReview,
                n.getCreatedAt(),
                n.getUpdatedAt(),
                attachments == null ? List.of() : attachments
        );
    }
}
