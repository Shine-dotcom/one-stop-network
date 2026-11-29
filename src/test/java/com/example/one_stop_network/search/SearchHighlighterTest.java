package com.example.one_stop_network.search;

import com.example.one_stop_network.search.dto.HighlightSegment;
import com.example.one_stop_network.search.util.SearchHighlighter;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchHighlighterTest {

    @Test
    void tokenizeSplitsByWhitespaceAndDeduplicates() {
        assertEquals(List.of("社区", "通知"), SearchHighlighter.tokenize(" 社区  通知 社区 "));
        assertEquals(List.of(), SearchHighlighter.tokenize("   "));
        assertEquals(6, SearchHighlighter.tokenize("a b c d e f g").size());
    }

    @Test
    void plainStripsHtmlTags() {
        assertEquals("关于 2026 年 秋季学期安排", SearchHighlighter.plain("<p>关于 2026 年 <b>秋季</b>学期安排</p>"));
    }

    @Test
    void highlightMarksAllOccurrencesCaseInsensitively() {
        List<HighlightSegment> segments = SearchHighlighter.highlight("社区通知：社区服务中心开放", List.of("社区"), 200);

        assertEquals("社区", segments.get(0).text());
        assertTrue(segments.get(0).hit());
        assertEquals("通知：", segments.get(1).text());
        assertFalse(segments.get(1).hit());
        assertEquals("社区", segments.get(2).text());
        assertTrue(segments.get(2).hit());
        assertEquals("服务中心开放", segments.get(3).text());
        assertFalse(segments.get(3).hit());
        assertEquals("社区通知：社区服务中心开放",
                segments.stream().map(HighlightSegment::text).reduce("", String::concat));
    }

    @Test
    void highlightTruncatesAroundFirstHitAndAddsEllipsis() {
        String content = "前言".repeat(100) + "关键词" + "后文".repeat(100);
        List<HighlightSegment> segments = SearchHighlighter.highlight(content, List.of("关键词"), 60);
        String joined = segments.stream().map(HighlightSegment::text).reduce("", String::concat);

        assertTrue(joined.startsWith("…"));
        assertTrue(joined.endsWith("…"));
        assertTrue(joined.contains("关键词"));
        assertTrue(segments.stream().anyMatch(HighlightSegment::hit));
        assertTrue(joined.length() <= 62);
    }

    @Test
    void highlightHandlesEmptyTextAndNoTerms() {
        assertTrue(SearchHighlighter.highlight(null, List.of("a"), 100).isEmpty());
        List<HighlightSegment> segments = SearchHighlighter.highlight("纯文本", List.of(), 100);
        assertEquals(1, segments.size());
        assertFalse(segments.get(0).hit());
    }
}
