package com.example.one_stop_network.search.dto;

import com.example.one_stop_network.news.entity.News;
import com.example.one_stop_network.news.enums.NewsStatus;
import com.example.one_stop_network.search.util.SearchHighlighter;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 一条全局检索命中结果。
 *
 * 标题、摘要、正文片段都以「高亮片段」返回，命中词由前端渲染为 &lt;mark&gt;。
 * matchedFields 说明本条结果在哪些字段上命中（标题/摘要/正文/发文部门），
 * 便于用户判断相关性，也用于在列表里给出「命中正文」之类的提示。
 */
public record SearchHitView(
        Long id,
        String title,
        List<HighlightSegment> titleSegments,
        String summary,
        List<HighlightSegment> summarySegments,
        String snippet,
        List<HighlightSegment> snippetSegments,
        Long columnId,
        String columnName,
        Long authorId,
        String authorName,
        String publisherName,
        Instant publishTime,
        String publishTimeText,
        String displayStatus,
        String displayStatusLabel,
        String displayStatusColor,
        String workflowStatus,
        String workflowStatusLabel,
        List<String> matchedFields
) {

    private static final DateTimeFormatter FULL =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    public static SearchHitView of(News n, List<String> terms) {
        String title = n.getTitle() == null ? "" : n.getTitle();
        String summary = n.getSummary();
        String content = n.getContent();

        List<String> matched = new ArrayList<>(4);
        if (SearchHighlighter.containsAny(SearchHighlighter.plain(title), terms)) {
            matched.add("标题");
        }
        if (SearchHighlighter.containsAny(SearchHighlighter.plain(summary), terms)) {
            matched.add("摘要");
        }
        if (SearchHighlighter.containsAny(SearchHighlighter.plain(content), terms)) {
            matched.add("正文");
        }
        if (SearchHighlighter.containsAny(n.getPublisherName(), terms)) {
            matched.add("发文部门");
        }
        if (matched.isEmpty()) {
            matched.add("条件匹配");
        }

        Instant publishTime = n.getPublishTime();
        NewsStatus status = n.getStatus();
        boolean hasSummary = summary != null && !summary.isBlank();
        List<HighlightSegment> summarySegments = hasSummary
                ? SearchHighlighter.highlight(summary, terms, 180)
                : List.of();
        List<HighlightSegment> snippetSegments = SearchHighlighter.highlight(content, terms, 220);
        String snippet = snippetSegments.stream().map(HighlightSegment::text)
                .collect(Collectors.joining());

        return new SearchHitView(
                n.getId(),
                title,
                SearchHighlighter.highlight(title, terms, 180),
                summary,
                summarySegments,
                snippet,
                snippetSegments,
                n.getColumn().getId(),
                n.getColumn().getName(),
                n.getAuthorId(),
                n.getAuthorName(),
                n.getPublisherName(),
                publishTime,
                publishTime == null ? null : FULL.format(publishTime),
                status.displayStatus().name(),
                status.displayStatus().getLabel(),
                status.displayStatus().getColor(),
                status.name(),
                status.getLabel(),
                List.copyOf(matched)
        );
    }
}
