package com.example.one_stop_network.evaluation.security;

import com.example.one_stop_network.security.*;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.common.exception.BizException;
import org.springframework.stereotype.Component;

@Component
public class EvaluationAccess {
    private final CurrentUserResolver users;
    @org.springframework.beans.factory.annotation.Value("${evaluation.export.enabled:true}")
    private boolean exportEnabled = true;
    @org.springframework.beans.factory.annotation.Value("${evaluation.review.authority:ROLE_TEACHER}")
    private String reviewAuthority = "ROLE_TEACHER";
    public EvaluationAccess(CurrentUserResolver users) { this.users = users; }
    public CurrentUser current() { return users.requireCurrentUser(); }
    public boolean admin() { var u = current(); return u.hasRole(RoleType.ADMIN) || u.hasRole(RoleType.SUPER_ADMIN); }
    /** 申报周期管理：辅导员（ADMIN）、超管、校领导。 */
    public boolean periodAdmin() { var u = current(); return admin() || u.hasRole(RoleType.SCHOOL_LEADER); }
    public void requirePeriodAdmin() { if (!periodAdmin()) throw BizException.forbidden("仅辅导员、校领导或超管可管理申报周期"); }
    public boolean reviewer() { var u=current(); return admin() || (u.authorities()!=null && u.authorities().contains(reviewAuthority)); }
    public void requireExport() { requireReviewer(); if(!exportEnabled) throw BizException.forbidden("导出功能未启用"); }
    /**
     * 申报清单导出：仅辅导员（ADMIN）、校领导与超管可用。
     * 普通审核老师无导出权限，前端不渲染入口，直接调用接口也会被拦截。
     */
    public boolean submissionListExportAllowed() {
        var u = current();
        return u.hasRole(RoleType.ADMIN) || u.hasRole(RoleType.SCHOOL_LEADER) || u.hasRole(RoleType.SUPER_ADMIN);
    }
    public void requireSubmissionListExport() {
        if (!submissionListExportAllowed()) throw BizException.forbidden("当前角色无申报清单导出权限");
        if (!exportEnabled) throw BizException.forbidden("导出功能未启用");
    }
    /** 校领导与超管可跨班级导出；辅导员仅限单个班级。 */
    public boolean exportWholeYearAllowed() {
        var u = current();
        return u.hasRole(RoleType.SCHOOL_LEADER) || u.hasRole(RoleType.SUPER_ADMIN);
    }
    public void requireAdmin() { if (!admin()) throw BizException.forbidden("需要管理员权限"); }
    public void requireReviewer() { if (!reviewer()) throw BizException.forbidden("需要审核教师权限"); }
    public void requireOwnerOrAdmin(Long userId) {
        if (!admin() && !current().id().equals(userId)) throw BizException.forbidden("仅可修改本人申报");
    }
    public void requireReadable(Long userId) {
        if (!reviewer() && !current().id().equals(userId)) throw BizException.forbidden("仅可查看本人数据");
    }
}
