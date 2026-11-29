package com.example.one_stop_network.news.dto;

/** 栏目创建/修改请求（管理员维护栏目） */
public record NewsColumnRequest(
        String name,
        String description,
        Integer sortOrder,
        Boolean enabled
) {
}
