package com.example.one_stop_network.search.util;

import com.example.one_stop_network.search.dto.HighlightSegment;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 关键词切分与高亮工具。
 *
 * 设计要点：
 * - 只在纯文本上做匹配：正文先去掉 HTML 标签，再压缩空白，避免把标签切进高亮片段；
 * - 返回「片段 + 是否命中」结构，前端渲染成 &lt;mark&gt;，后端不拼 HTML，天然防 XSS；
 * - 摘要/正文过长时按首个命中位置截取窗口，并补「…」，保证列表里能看到命中上下文。
 */
public final class SearchHighlighter {

    /** 一次检索最多拆分的词数，防止极端输入放大查询 */
    private static final int MAX_TERMS = 6;
    /** 单个词最长长度 */
    private static final int MAX_TERM_LENGTH = 40;
    private static final int MAX_OCCURRENCES_PER_TERM = 200;

    private static final Pattern HTML_TAG = Pattern.compile("<[^>]+>");
    /** 块级标签替换为空格，避免去掉标签后段落文字粘连 */
    private static final Pattern BLOCK_TAG = Pattern.compile(
            "</?(p|div|br|li|ul|ol|h[1-6]|tr|td|th|section|article|blockquote)\\b[^>]*>",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private SearchHighlighter() {
    }

    /**
     * 按空白拆分关键词：多个词之间为「与」关系（每个词都必须命中某个字段）。
     * 去重、去空、限长。
     */
    public static List<String> tokenize(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return List.of();
        }
        Set<String> terms = new LinkedHashSet<>();
        for (String raw : WHITESPACE.split(keyword.trim())) {
            String term = raw.trim();
            if (term.isEmpty()) {
                continue;
            }
            if (term.length() > MAX_TERM_LENGTH) {
                term = term.substring(0, MAX_TERM_LENGTH);
            }
            terms.add(term);
            if (terms.size() >= MAX_TERMS) {
                break;
            }
        }
        return List.copyOf(terms);
    }

    /** 正文/摘要转纯文本：去标签、压缩空白 */
    public static String plain(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String spaced = BLOCK_TAG.matcher(text).replaceAll(" ");
        String withoutTags = HTML_TAG.matcher(spaced).replaceAll("");
        return WHITESPACE.matcher(withoutTags).replaceAll(" ").trim();
    }

    /** 文本是否命中任意关键词（用于判断「命中字段」） */
    public static boolean containsAny(String text, List<String> terms) {
        if (text == null || text.isEmpty() || terms.isEmpty()) {
            return false;
        }
        for (String term : terms) {
            if (indexOfIgnoreCase(text, term, 0) >= 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * 生成高亮片段。
     *
     * @param text      原始文本（可以是含 HTML 的正文）
     * @param terms     关键词列表
     * @param maxLength 最多展示的字符数（超出时围绕首个命中位置截取）
     */
    public static List<HighlightSegment> highlight(String text, List<String> terms, int maxLength) {
        String clean = plain(text);
        if (clean.isEmpty()) {
            return List.of();
        }
        int limit = Math.max(maxLength, 20);

        int firstHit = -1;
        for (String term : terms) {
            int idx = indexOfIgnoreCase(clean, term, 0);
            if (idx >= 0 && (firstHit < 0 || idx < firstHit)) {
                firstHit = idx;
            }
        }

        int start = 0;
        int end = clean.length();
        if (end - start > limit) {
            if (firstHit > limit / 4) {
                start = Math.max(0, firstHit - limit / 4);
            }
            end = Math.min(clean.length(), start + limit);
            start = Math.max(0, end - limit);
        }

        String window = clean.substring(start, end);
        boolean[] mask = new boolean[window.length()];
        for (String term : terms) {
            markOccurrences(window, term, mask);
        }

        List<HighlightSegment> segments = new ArrayList<>();
        if (start > 0) {
            segments.add(HighlightSegment.plain("…"));
        }
        int i = 0;
        while (i < window.length()) {
            boolean hit = mask[i];
            int j = i + 1;
            while (j < window.length() && mask[j] == hit) {
                j++;
            }
            segments.add(new HighlightSegment(window.substring(i, j), hit));
            i = j;
        }
        if (end < clean.length()) {
            segments.add(HighlightSegment.plain("…"));
        }
        return merge(segments);
    }

    /** 摘要优先：有摘要用摘要，没有摘要时用正文片段 */
    public static List<HighlightSegment> summarize(String summary, String content,
                                                   List<String> terms, int maxLength) {
        String plainSummary = plain(summary);
        if (!plainSummary.isEmpty()) {
            return highlight(plainSummary, terms, maxLength);
        }
        return highlight(content, terms, maxLength);
    }

    private static void markOccurrences(String text, String term, boolean[] mask) {
        if (term.isEmpty()) {
            return;
        }
        int from = 0;
        int count = 0;
        while (from <= text.length() - term.length() && count < MAX_OCCURRENCES_PER_TERM) {
            int idx = indexOfIgnoreCase(text, term, from);
            if (idx < 0) {
                return;
            }
            for (int k = idx; k < idx + term.length(); k++) {
                mask[k] = true;
            }
            from = idx + term.length();
            count++;
        }
    }

    private static int indexOfIgnoreCase(String text, String term, int from) {
        if (term == null || term.isEmpty()) {
            return -1;
        }
        int last = text.length() - term.length();
        for (int i = Math.max(from, 0); i <= last; i++) {
            if (text.regionMatches(true, i, term, 0, term.length())) {
                return i;
            }
        }
        return -1;
    }

    private static List<HighlightSegment> merge(List<HighlightSegment> segments) {
        List<HighlightSegment> merged = new ArrayList<>(segments.size());
        for (HighlightSegment s : segments) {
            if (s.text().isEmpty()) {
                continue;
            }
            if (!merged.isEmpty() && merged.get(merged.size() - 1).hit() == s.hit()) {
                HighlightSegment last = merged.remove(merged.size() - 1);
                merged.add(new HighlightSegment(last.text() + s.text(), s.hit()));
            } else {
                merged.add(s);
            }
        }
        return List.copyOf(merged);
    }
}
