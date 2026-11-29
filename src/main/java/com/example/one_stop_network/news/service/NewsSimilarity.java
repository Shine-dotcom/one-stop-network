package com.example.one_stop_network.news.service;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 新闻内容相似度校验（重复提交防护）：
 * 归一化（去空白/标点、转小写）后按字符二元组计算 Jaccard 相似度。
 * 相似度达到阈值（默认 90%）时，不允许再进入待审核队列。
 */
public final class NewsSimilarity {

    private NewsSimilarity() {
    }

    public static double similarity(String a, String b) {
        String na = normalize(a);
        String nb = normalize(b);
        if (na.isEmpty() || nb.isEmpty()) {
            return na.equals(nb) ? 1.0 : 0.0;
        }
        Set<String> sa = bigrams(na);
        Set<String> sb = bigrams(nb);
        if (sa.isEmpty() || sb.isEmpty()) {
            return na.equals(nb) ? 1.0 : 0.0;
        }
        Set<String> intersection = new HashSet<>(sa);
        intersection.retainAll(sb);
        Set<String> union = new HashSet<>(sa);
        union.addAll(sb);
        return (double) intersection.size() / union.size();
    }

    private static String normalize(String s) {
        if (s == null) {
            return "";
        }
        return s.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}，。！？；：、“”‘’（）《》【】—…·]+", "");
    }

    private static Set<String> bigrams(String s) {
        Set<String> grams = new HashSet<>();
        if (s.length() < 2) {
            grams.add(s);
            return grams;
        }
        for (int i = 0; i < s.length() - 1; i++) {
            grams.add(s.substring(i, i + 2));
        }
        return grams;
    }
}
