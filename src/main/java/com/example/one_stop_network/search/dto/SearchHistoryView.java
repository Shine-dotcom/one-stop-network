package com.example.one_stop_network.search.dto;

import com.example.one_stop_network.search.entity.SearchHistory;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 最近检索历史视图：前端一键再次检索时按这些条件重新查询。
 */
public record SearchHistoryView(
        Long id,
        String keyword,
        String range,
        String fromDate,
        String toDate,
        Long columnId,
        String columnName,
        String publisher,
        String status,
        String sort,
        Integer pageSize,
        Integer resultCount,
        Instant searchedAt,
        String searchedAtText,
        String label
) {

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault());

    public static SearchHistoryView from(SearchHistory h) {
        return new SearchHistoryView(
                h.getId(),
                h.getKeyword(),
                h.getRange(),
                h.getFromDate(),
                h.getToDate(),
                h.getColumnId(),
                h.getColumnName(),
                h.getPublisher(),
                h.getStatus(),
                h.getSort(),
                h.getPageSize(),
                h.getResultCount(),
                h.getSearchedAt(),
                h.getSearchedAt() == null ? null : TIME.format(h.getSearchedAt()),
                buildLabel(h)
        );
    }

    /** 条件摘要：近 7 天 · 通知公告 · 张老师 · 已发布 */
    private static String buildLabel(SearchHistory h) {
        List<String> parts = new ArrayList<>(4);
        if (h.getRange() != null && !h.getRange().isBlank()) {
            parts.add(switch (h.getRange()) {
                case "7d" -> "近 7 天";
                case "30d" -> "近 30 天";
                case "custom" -> h.getFromDate() != null || h.getToDate() != null
                        ? (h.getFromDate() == null ? "…" : h.getFromDate())
                        + " 至 " + (h.getToDate() == null ? "…" : h.getToDate())
                        : "自定义时间";
                default -> "不限时间";
            });
        } else if (h.getFromDate() != null || h.getToDate() != null) {
            parts.add((h.getFromDate() == null ? "…" : h.getFromDate())
                    + " 至 " + (h.getToDate() == null ? "…" : h.getToDate()));
        }
        if (h.getColumnName() != null && !h.getColumnName().isBlank()) {
            parts.add(h.getColumnName());
        }
        if (h.getPublisher() != null && !h.getPublisher().isBlank()) {
            parts.add(h.getPublisher());
        }
        if (h.getStatus() != null && !h.getStatus().isBlank()) {
            parts.add(statusLabel(h.getStatus()));
        }
        return parts.isEmpty() ? "全部公告" : String.join(" · ", parts);
    }

    private static String statusLabel(String status) {
        return switch (status) {
            case "PUBLISHED" -> "已发布";
            case "APPROVED" -> "待发布";
            case "PENDING_REVIEW" -> "待审核";
            case "IN_REVIEW" -> "审核中";
            case "REJECTED" -> "被打回";
            case "DRAFT" -> "草稿";
            default -> status;
        };
    }
}
