package com.example.one_stop_network.news.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * 栏目（4.1：新闻依靠栏目实现检索，不使用标签）。
 * 栏目由管理员维护，新闻必须归属一个栏目。
 */
@Entity
@Table(name = "news_column")
public class NewsColumn {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 栏目名称，唯一 */
    @Column(nullable = false, unique = true, length = 64)
    private String name;

    /** 栏目简介 */
    @Column(length = 512)
    private String description;

    /** 排序权重，越小越靠前 */
    @Column(nullable = false)
    private Integer sortOrder = 0;

    /** 是否启用，停用后前台不可见 */
    @Column(nullable = false)
    private Boolean enabled = true;

    /**
     * 固定栏目：系统内置，不可删除、不可改名（可调顺序/简介/启停）。
     * 由 DataSeeder 初始化，避免管理员误删后前台导航缺一块。
     */
    @Column(nullable = false)
    private Boolean builtin = false;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Integer getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public Boolean getBuiltin() {
        return builtin;
    }

    public void setBuiltin(Boolean builtin) {
        this.builtin = builtin;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
