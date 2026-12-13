package com.example.one_stop_network.news.enums;

/**
 * 系统角色。authority 与 Spring Security 的 GrantedAuthority 字符串对应。
 *
 * TODO（用户模块对接）：用户/认证模块落地后，角色与 authority 的分配以用户模块为准，
 * 这里仅作为新闻模块权限判断的契约。
 */
public enum RoleType {
    SUPER_ADMIN("ROLE_SUPER_ADMIN", "超级管理员"),
    ADMIN("ROLE_ADMIN", "管理员"),
    SCHOOL_LEADER("ROLE_SCHOOL_LEADER", "校领导"),
    TEACHER("ROLE_TEACHER", "普通老师"),
    /**
     * 学生基础身份：只要开通学生账号就拥有 ROLE_STUDENT，标签是“普通学生”。
     * 班委/学生会等更高等级由 {@code StudentRoleLevel} 追加对应 authority。
     * （新闻审核第三级在界面上叫“学生会/班委”，名称见 {@code ReviewLevel}，不要混用这里的标签。）
     */
    STUDENT("ROLE_STUDENT", "普通学生"),
    /** 学生角色权限等级（名单导入后由辅导员/超管调整，见 StudentRoleLevel）。 */
    CLASS_COMMITTEE("ROLE_CLASS_COMMITTEE", "班委"),
    STUDENT_UNION("ROLE_STUDENT_UNION", "院学生会"),
    SCHOOL_UNION("ROLE_SCHOOL_UNION", "校学生会");

    private final String authority;
    private final String label;

    RoleType(String authority, String label) {
        this.authority = authority;
        this.label = label;
    }

    public String authority() {
        return authority;
    }

    public String getLabel() {
        return label;
    }
}
