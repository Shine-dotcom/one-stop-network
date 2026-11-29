package com.example.one_stop_network.search.dto;

/**
 * 高亮片段：把一段文本切成「命中 / 未命中」片段，由前端渲染为 &lt;mark&gt;，
 * 避免后端直接输出 HTML（防 XSS）。
 */
public record HighlightSegment(String text, boolean hit) {

    public static HighlightSegment plain(String text) {
        return new HighlightSegment(text, false);
    }

    public static HighlightSegment hit(String text) {
        return new HighlightSegment(text, true);
    }
}
