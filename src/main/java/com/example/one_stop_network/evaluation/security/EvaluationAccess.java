package com.example.one_stop_network.evaluation.security;

import com.example.one_stop_network.evaluation.roster.TeacherClassBinding;
import com.example.one_stop_network.evaluation.roster.TeacherClassBindingRepository;
import com.example.one_stop_network.security.*;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.common.exception.BizException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 综测模块权限口径。
 *
 * <p>角色模型（可叠加）：管理员/超管是全量权限；辅导员是管理员的部分权限；
 * 班主任只对 {@code teacher_class_binding} 里绑定的班级有成绩导入、周期管理、
 * 申报审核与导出权限；校领导看全校，但申报只处理被 {@link PushTarget 推送}给校领导的那些。</p>
 */
@Component
public class EvaluationAccess {

    /** 推送审核的目标角色。 */
    public enum PushTarget { COUNSELOR, SCHOOL_LEADER }

    private final CurrentUserResolver users;
    /** 测试可直接用单参构造；运行时由 Spring 注入绑定表以做班主任班级范围校验。 */
    private final TeacherClassBindingRepository bindings;
    @org.springframework.beans.factory.annotation.Value("${evaluation.export.enabled:true}")
    private boolean exportEnabled = true;
    @org.springframework.beans.factory.annotation.Value("${evaluation.review.authority:ROLE_TEACHER}")
    private String reviewAuthority = "ROLE_TEACHER";

    public EvaluationAccess(CurrentUserResolver users) { this(users, null); }

    @Autowired
    public EvaluationAccess(CurrentUserResolver users, TeacherClassBindingRepository bindings) {
        this.users = users;
        this.bindings = bindings;
    }

    public CurrentUser current() { return users.requireCurrentUser(); }

    public boolean admin() { var u = current(); return u.hasRole(RoleType.ADMIN) || u.hasRole(RoleType.SUPER_ADMIN); }

    /** 辅导员：管理员的部分权限，见 {@link RoleType#COUNSELOR}。 */
    public boolean counselor() { return current().hasRole(RoleType.COUNSELOR); }

    /** 班主任：只看绑定班级。 */
    public boolean headTeacher() { return current().hasRole(RoleType.HEAD_TEACHER); }

    /** 校领导：全校范围，但申报只处理被推送的条目。 */
    public boolean schoolLeader() { return current().hasRole(RoleType.SCHOOL_LEADER); }

    /** 管理员或辅导员：综测业务侧共用口径。 */
    public boolean adminOrCounselor() { return admin() || counselor(); }

    /** 管理员、辅导员、班主任：有本范围的周期与成绩管理权。 */
    public boolean classManager() { return adminOrCounselor() || headTeacher(); }

    /** 申报周期管理：管理员、辅导员、班主任、超管、校领导。 */
    public boolean periodAdmin() {
        var u = current();
        return adminOrCounselor() || u.hasRole(RoleType.HEAD_TEACHER) || u.hasRole(RoleType.SCHOOL_LEADER);
    }

    public void requirePeriodAdmin() {
        if (!periodAdmin()) throw BizException.forbidden("仅辅导员、班主任、校领导或超管可管理申报周期");
    }

    /** 审核：管理员、辅导员、班主任、校领导与配置的审核教师 authority。 */
    public boolean reviewer() {
        var u = current();
        return adminOrCounselor() || u.hasRole(RoleType.HEAD_TEACHER) || u.hasRole(RoleType.SCHOOL_LEADER)
                || (u.authorities()!=null && u.authorities().contains(reviewAuthority));
    }

    public void requireExport() { requireReviewer(); if(!exportEnabled) throw BizException.forbidden("导出功能未启用"); }

    /**
     * 申报清单导出：管理员、辅导员、班主任、校领导与超管可用。
     * 普通审核老师无导出权限，前端不渲染入口，直接调用接口也会被拦截。
     */
    public boolean submissionListExportAllowed() {
        var u = current();
        return adminOrCounselor() || u.hasRole(RoleType.HEAD_TEACHER) || u.hasRole(RoleType.SCHOOL_LEADER);
    }

    public void requireSubmissionListExport() {
        if (!submissionListExportAllowed()) throw BizException.forbidden("当前角色无申报清单导出权限");
        if (!exportEnabled) throw BizException.forbidden("导出功能未启用");
    }

    /** 校领导与超管可跨班级/全学年导出；辅导员、班主任只限本人范围（班级必填）。 */
    public boolean exportWholeYearAllowed() {
        var u = current();
        return u.hasRole(RoleType.SCHOOL_LEADER) || u.hasRole(RoleType.SUPER_ADMIN);
    }

    public void requireAdmin() { if (!admin()) throw BizException.forbidden("需要管理员权限"); }

    /** 学生角色等级调整：管理员、辅导员或超管。 */
    public boolean studentRoleAdmin() { return adminOrCounselor(); }

    public void requireStudentRoleAdmin() {
        if (!studentRoleAdmin()) throw BizException.forbidden("仅辅导员与超管可调整学生角色权限等级");
    }

    public void requireReviewer() { if (!reviewer()) throw BizException.forbidden("需要审核教师权限"); }

    /* ---------------- 班主任班级范围 ---------------- */

    /** 当前账号被绑定为班主任的班级；非班主任返回空集合。 */
    public Set<String> headTeacherClasses() {
        var u = current();
        if (!u.hasRole(RoleType.HEAD_TEACHER) || bindings == null || u.id() == null) return Set.of();
        LinkedHashSet<String> classes = new LinkedHashSet<>();
        for (TeacherClassBinding binding : bindings.findByUserIdOrderByClassNameAsc(u.id())) {
            if (binding.getClassName() != null && !binding.getClassName().isBlank()) {
                classes.add(binding.getClassName().strip());
            }
        }
        return classes;
    }

    /**
     * 是否可操作指定班级。
     *
     * <p>管理员/辅导员/校领导不受限；班主任只能操作绑定过的班级；
     * 普通老师的现有口径（可审核全部班级）保持不变。</p>
     */
    public boolean canAccessClass(String className) {
        var u = current();
        if (adminOrCounselor() || u.hasRole(RoleType.SCHOOL_LEADER)) return true;
        if (u.hasRole(RoleType.HEAD_TEACHER)) {
            return className != null && headTeacherClasses().contains(className.strip());
        }
        return true;
    }

    public void requireClassAccess(String className) {
        if (!canAccessClass(className)) {
            throw BizException.forbidden("仅可操作本人担任班主任的班级："
                    + (className == null ? "未指定班级" : className));
        }
    }

    /** 班主任可选/可见的班级；其它角色返回传入的全集。 */
    public List<String> visibleClasses(List<String> allClasses) {
        var u = current();
        if (!u.hasRole(RoleType.HEAD_TEACHER) || adminOrCounselor() || u.hasRole(RoleType.SCHOOL_LEADER)) {
            return allClasses;
        }
        Set<String> mine = headTeacherClasses();
        return allClasses.stream().filter(mine::contains).toList();
    }

    /* ---------------- 推送审核 ---------------- */

    /** 校领导只能看到被明确推送给校领导的申报，避免全校待办把人压垮。 */
    public boolean seesOnlyPushedSubmissions() {
        var u = current();
        return u.hasRole(RoleType.SCHOOL_LEADER) && !admin() && !counselor();
    }

    /** 推送审核：任何有审核权的账号都可以把材料转给辅导员或校领导。 */
    public void requirePushTarget(PushTarget target) {
        if (target == null) throw BizException.badRequest("请选择推送对象：辅导员或校领导");
        requireReviewer();
    }

    public void requireOwnerOrAdmin(Long userId) {
        if (!admin() && !current().id().equals(userId)) throw BizException.forbidden("仅可修改本人申报");
    }

    public void requireReadable(Long userId) {
        if (!reviewer() && !current().id().equals(userId)) throw BizException.forbidden("仅可查看本人数据");
    }
}
