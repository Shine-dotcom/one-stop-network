package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.common.exception.BizException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 教师账号角色：教师档案里可多选叠加的授权等级。
 *
 * <p>角色只是账号 authorities 的投影，教师档案不单独存角色字段：
 * 普通老师 = ROLE_TEACHER（基础身份，任何教师账号都有）；
 * 辅导员 = +ROLE_COUNSELOR；班主任 = +ROLE_HEAD_TEACHER（必须绑定班级）；
 * 校领导 = +ROLE_SCHOOL_LEADER。管理员（ROLE_ADMIN/ROLE_SUPER_ADMIN）是另一套身份，
 * 不会因为这里的勾选被移除。</p>
 */
public enum TeacherRole {

    TEACHER("TEACHER", "普通老师", List.of("ROLE_TEACHER")),
    COUNSELOR("COUNSELOR", "辅导员", List.of("ROLE_TEACHER", "ROLE_COUNSELOR")),
    HEAD_TEACHER("HEAD_TEACHER", "班主任", List.of("ROLE_TEACHER", "ROLE_HEAD_TEACHER")),
    SCHOOL_LEADER("SCHOOL_LEADER", "校领导", List.of("ROLE_TEACHER", "ROLE_SCHOOL_LEADER"));

    /** 教师账号始终保留的基础身份。 */
    static final String BASE_AUTHORITY = "ROLE_TEACHER";

    /** 由教师角色管理维护的 authority；调整时整体替换，避免残留旧角色。 */
    private static final Set<String> MANAGED = Set.of(
            "ROLE_TEACHER", "ROLE_COUNSELOR", "ROLE_HEAD_TEACHER", "ROLE_SCHOOL_LEADER");

    private final String code;
    private final String label;
    private final List<String> authorities;

    TeacherRole(String code, String label, List<String> authorities) {
        this.code = code;
        this.label = label;
        this.authorities = authorities;
    }

    public String getCode() { return code; }

    public String getLabel() { return label; }

    public List<String> getAuthorities() { return authorities; }

    /** 该角色额外代表的 authority（不含基础 ROLE_TEACHER）。 */
    public String extraAuthority() { return authorities.get(authorities.size() - 1); }

    /** 解析前端/接口传入的角色编码；null 或空串表示“未指定”。 */
    public static TeacherRole parse(String value) {
        if (value == null || value.isBlank()) return null;
        String text = value.strip();
        for (TeacherRole role : values()) {
            if (role.code.equalsIgnoreCase(text) || role.label.equals(text)) return role;
        }
        throw BizException.badRequest("角色不合法：" + text);
    }

    /** 解析多选角色：至少一个；未知编码直接 400。 */
    public static Set<TeacherRole> parseAll(Collection<String> values) {
        if (values == null || values.isEmpty()) {
            throw BizException.badRequest("请至少选择一个教师角色");
        }
        Set<TeacherRole> result = new LinkedHashSet<>();
        for (String value : values) {
            TeacherRole role = parse(value);
            if (role != null) result.add(role);
        }
        // 普通老师是基础身份，永远保留，避免出现“无任何角色”的账号。
        result.add(TEACHER);
        return result;
    }

    /** 从现有 authority 列表解析出角色集合（普通老师始终包含）。 */
    public static Set<TeacherRole> ofAuthorities(Collection<String> authorities) {
        Set<TeacherRole> roles = new LinkedHashSet<>();
        roles.add(TEACHER);
        if (authorities == null) return roles;
        for (TeacherRole role : values()) {
            if (role == TEACHER) continue;
            if (authorities.stream().anyMatch(item -> item != null && role.extraAuthority().equalsIgnoreCase(item.strip()))) {
                roles.add(role);
            }
        }
        return roles;
    }

    /**
     * 批量导入时的兜底识别：教师模板没有独立角色列，按“职务”文本判断，
     * 职务包含“辅导员/校领导”就授予对应角色（可叠加）。
     *
     * <p>班主任必须绑定班级，导入文件没有班级列，因此这里不自动授予班主任：
     * 需要在教师档案的「角色」里勾选班主任并选择所带班级。</p>
     */
    public static Set<TeacherRole> fromPosition(String position) {
        Set<TeacherRole> roles = new LinkedHashSet<>();
        roles.add(TEACHER);
        if (position == null) return roles;
        if (position.contains("辅导员")) roles.add(COUNSELOR);
        if (position.contains("校领导") || position.contains("校级领导")) roles.add(SCHOOL_LEADER);
        return roles;
    }

    /** 角色集合对应的 authorities，按固定顺序输出。 */
    public static String authoritiesCsv(Collection<TeacherRole> roles) {
        Set<TeacherRole> selected = new LinkedHashSet<>();
        if (roles != null) selected.addAll(roles);
        selected.add(TEACHER);
        List<String> authorities = new ArrayList<>();
        for (TeacherRole role : values()) {
            if (!selected.contains(role)) continue;
            for (String authority : role.authorities) {
                if (!authorities.contains(authority)) authorities.add(authority);
            }
        }
        if (!authorities.contains(BASE_AUTHORITY)) authorities.add(0, BASE_AUTHORITY);
        return String.join(",", authorities);
    }

    /**
     * 在保留管理员/校领导等非教师侧身份的前提下，把教师侧角色整体替换为目标集合。
     *
     * @param existing 账号当前 authorities（逗号分隔，可为 null）
     */
    public static String mergeInto(String existing, Collection<TeacherRole> roles) {
        List<String> kept = new ArrayList<>();
        if (existing != null) {
            for (String item : existing.split(",")) {
                String value = item.strip();
                if (value.isEmpty() || MANAGED.contains(value)) continue;
                if (!kept.contains(value)) kept.add(value);
            }
        }
        String teacherSide = authoritiesCsv(roles);
        if (!kept.isEmpty()) kept.add(teacherSide);
        return kept.isEmpty() ? teacherSide : String.join(",", kept);
    }
}
