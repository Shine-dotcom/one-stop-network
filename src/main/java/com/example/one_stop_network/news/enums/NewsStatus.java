package com.example.one_stop_network.news.enums;

/**
 * 新闻状态（内部工作流）。
 *
 * 对外（前台列表/详情）只呈现两种状态：{@link #DRAFT} 草稿、{@link #PUBLISHED} 已发布，
 * 通过 {@link #displayStatus()} 收敛。内部保留三级审核工作流：
 *
 * 草稿 DRAFT --提交--> 待审核 PENDING_REVIEW --认领--> 审核中 IN_REVIEW
 *   --本级通过-->（下一级）待审核 ... --三级全部通过--> 已通过 APPROVED
 *   --管理员发布--> 已发布 PUBLISHED
 *   --任一级驳回（意见必填）--> 被打回 REJECTED --修改后重新提交--> 待审核
 *
 * 规则：已发布内容全部字段锁定，不可编辑，不可撤回发布；
 * 如需调整只能删除后重新发布一条新新闻（新 ID，不与原记录关联）。
 */
public enum NewsStatus {
    DRAFT("草稿", "#9E9E9E"),
    PENDING_REVIEW("待审核", "#FFC107"),
    IN_REVIEW("审核中", "#FB8C00"),
    APPROVED("已通过（待发布）", "#1E88E5"),
    REJECTED("被打回", "#F44336"),
    PUBLISHED("已发布", "#4CAF50");

    private final String label;
    private final String color;

    NewsStatus(String label, String color) {
        this.label = label;
        this.color = color;
    }

    public String getLabel() {
        return label;
    }

    public String getColor() {
        return color;
    }

    /** 对外展示状态：只有草稿与已发布两种 */
    public NewsStatus displayStatus() {
        return this == PUBLISHED ? PUBLISHED : DRAFT;
    }

    /** 是否在审核队列中（排队/在审） */
    public boolean isInReviewQueue() {
        return this == PENDING_REVIEW || this == IN_REVIEW;
    }

    /** 内部是否可编辑（仅草稿/被打回） */
    public boolean isEditable() {
        return this == DRAFT || this == REJECTED;
    }

    /** 是否已发布 */
    public boolean isPublished() {
        return this == PUBLISHED;
    }
}
