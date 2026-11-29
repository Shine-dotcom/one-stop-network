package com.example.one_stop_network.search.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * 最近检索历史（按账号隔离，只保留最近 N 条）。
 *
 * 记录检索条件而不是结果快照：再次检索时按原条件重新查询，
 * 保证结果始终受当前权限与最新内容约束。
 */
@Entity
@Table(name = "search_history", indexes = {
        @Index(name = "idx_search_history_user_time", columnList = "user_id,searched_at")
})
public class SearchHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(length = 64)
    private String account;

    /** 关键词 */
    @Column(nullable = false, length = 200)
    private String keyword;

    /** 条件指纹：同账号同一组条件只保留一条（再次检索时刷新时间与结果数） */
    @Column(name = "filters_key", nullable = false, length = 400)
    private String filtersKey;

    /** 快捷时间区间：7d / 30d / custom / 空（不限） */
    @Column(length = 16)
    private String range;

    /** 起始日期（yyyy-MM-dd，含） */
    @Column(name = "from_date", length = 10)
    private String fromDate;
    /** 截止日期（yyyy-MM-dd，含） */
    @Column(name = "to_date", length = 10)
    private String toDate;

    @Column(name = "column_id")
    private Long columnId;

    /** 栏目名称快照，栏目改名后历史仍可读 */
    @Column(name = "column_name", length = 64)
    private String columnName;

    /** 发文部门 / 来源 */
    @Column(length = 64)
    private String publisher;

    /** 公告状态（仅后台管理端使用） */
    @Column(length = 32)
    private String status;

    @Column(length = 32)
    private String sort;

    @Column(name = "page_size")
    private Integer pageSize;

    @Column(name = "result_count")
    private Integer resultCount;

    @Column(name = "searched_at", nullable = false)
    private Instant searchedAt;

    @PrePersist
    void onCreate() {
        if (searchedAt == null) {
            searchedAt = Instant.now();
        }
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getAccount() {
        return account;
    }

    public void setAccount(String account) {
        this.account = account;
    }

    public String getKeyword() {
        return keyword;
    }

    public void setKeyword(String keyword) {
        this.keyword = keyword;
    }

    public String getFiltersKey() {
        return filtersKey;
    }

    public void setFiltersKey(String filtersKey) {
        this.filtersKey = filtersKey;
    }

    public String getRange() {
        return range;
    }

    public void setRange(String range) {
        this.range = range;
    }

    public String getFromDate() {
        return fromDate;
    }    public void setFromDate(String fromDate) {
        this.fromDate = fromDate;
    }

    public String getToDate() {
        return toDate;
    }

    public void setToDate(String toDate) {
        this.toDate = toDate;
    }

    public Long getColumnId() {
        return columnId;
    }

    public void setColumnId(Long columnId) {
        this.columnId = columnId;
    }

    public String getColumnName() {
        return columnName;
    }

    public void setColumnName(String columnName) {
        this.columnName = columnName;
    }

    public String getPublisher() {
        return publisher;
    }

    public void setPublisher(String publisher) {
        this.publisher = publisher;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getSort() {
        return sort;
    }

    public void setSort(String sort) {
        this.sort = sort;
    }

    public Integer getPageSize() {
        return pageSize;
    }

    public void setPageSize(Integer pageSize) {
        this.pageSize = pageSize;
    }

    public Integer getResultCount() {
        return resultCount;
    }

    public void setResultCount(Integer resultCount) {
        this.resultCount = resultCount;
    }

    public Instant getSearchedAt() {
        return searchedAt;
    }

    public void setSearchedAt(Instant searchedAt) {
        this.searchedAt = searchedAt;
    }
}
