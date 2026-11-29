package com.example.one_stop_network.news.enums;

/**
 * 审核级别（4.2 审核机制）：
 *   第一级 校领导（最高）
 *   第二级 普通老师
 *   第三级 学生会/班委（最低）
 *
 * 审核必须从底至顶逐级向上：第三级 → 第二级 → 第一级。
 * 审核人只能在其当前级别进行审核操作。
 */
public enum ReviewLevel {
    LEVEL3_STUDENT(3, "学生会/班委", RoleType.STUDENT),
    LEVEL2_TEACHER(2, "普通老师", RoleType.TEACHER),
    LEVEL1_SCHOOL_LEADER(1, "校领导", RoleType.SCHOOL_LEADER);

    /** 数字越小级别越高（第一级为最高级） */
    private final int order;
    private final String label;
    private final RoleType requiredRole;

    ReviewLevel(int order, String label, RoleType requiredRole) {
        this.order = order;
        this.label = label;
        this.requiredRole = requiredRole;
    }

    public int getOrder() {
        return order;
    }

    public String getLabel() {
        return label;
    }

    /** 在该级别执行审核所需的角色 */
    public RoleType requiredRole() {
        return requiredRole;
    }

    /** 最低级别（审核流程的起点） */
    public static ReviewLevel bottom() {
        return LEVEL3_STUDENT;
    }

    /**
     * 向上一个级别（从底至顶）：第三级 → 第二级 → 第一级。
     * 已是最高级（第一级）时返回 null，表示审核全部通过。
     */
    public ReviewLevel nextUp() {
        return switch (this) {
            case LEVEL3_STUDENT -> LEVEL2_TEACHER;
            case LEVEL2_TEACHER -> LEVEL1_SCHOOL_LEADER;
            case LEVEL1_SCHOOL_LEADER -> null;
        };
    }
}
