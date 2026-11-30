package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.common.exception.BizException;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 学生角色权限等级。
 *
 * <p>名单一旦导入即按 {@link #STUDENT}（普通学生）创建角色，后续由辅导员或超管按
 * “是否进入班委 / 院学生会 / 校学生会”调整等级；等级同时决定账号追加的
 * Spring Security authority，因此权限判断不需要在业务代码里散落等级判断。</p>
 */
public enum StudentRoleLevel {
    STUDENT("STUDENT", "普通学生", 1, List.of("ROLE_STUDENT")),
    CLASS_COMMITTEE("CLASS_COMMITTEE", "班委", 2, List.of("ROLE_STUDENT", "ROLE_CLASS_COMMITTEE")),
    COLLEGE_UNION("COLLEGE_UNION", "院学生会", 3, List.of("ROLE_STUDENT", "ROLE_STUDENT_UNION")),
    SCHOOL_UNION("SCHOOL_UNION", "校学生会", 4,
            List.of("ROLE_STUDENT", "ROLE_STUDENT_UNION", "ROLE_SCHOOL_UNION"));

    private final String code;
    private final String label;
    private final int level;
    private final List<String> authorities;

    StudentRoleLevel(String code, String label, int level, List<String> authorities) {
        this.code = code;
        this.label = label;
        this.level = level;
        this.authorities = authorities;
    }

    public String getCode() { return code; }
    public String getLabel() { return label; }
    public int getLevel() { return level; }
    public List<String> getAuthorities() { return authorities; }

    public static StudentRoleLevel parse(String value) {
        if (value == null || value.isBlank()) return STUDENT;
        String text = value.trim().toUpperCase(Locale.ROOT);
        return Arrays.stream(values())
                .filter(item -> item.code.equals(text) || item.name().equals(text))
                .findFirst()
                .orElseThrow(() -> BizException.badRequest("未知的学生角色等级：" + value));
    }

    /** 由权限等级数值反查，越界时按最接近的等级处理，避免历史数据导致页面报错。 */
    public static StudentRoleLevel ofLevel(Integer level) {
        if (level == null) return STUDENT;
        StudentRoleLevel best = STUDENT;
        for (StudentRoleLevel item : values()) {
            if (item.level <= level) best = item;
        }
        return best;
    }
}
