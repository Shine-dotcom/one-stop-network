package com.example.one_stop_network.news.dto;

import com.example.one_stop_network.news.enums.ReviewAction;

/**
 * 审核请求：审核人在其当前级别对新闻执行通过/打回。
 */
public record NewsReviewRequest(
        ReviewAction action,
        String comment
) {
}
