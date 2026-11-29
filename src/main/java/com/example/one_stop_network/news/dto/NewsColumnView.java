package com.example.one_stop_network.news.dto;

import com.example.one_stop_network.news.entity.NewsColumn;

/** 栏目视图 */
public record NewsColumnView(
        Long id,
        String name,
        String description,
        Integer sortOrder,
        Boolean enabled
) {
    public static NewsColumnView from(NewsColumn c) {
        return new NewsColumnView(c.getId(), c.getName(), c.getDescription(), c.getSortOrder(), c.getEnabled());
    }
}
