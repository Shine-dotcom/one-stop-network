package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.auth.service.AuthService;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.AuditEntry;
import com.example.one_stop_network.evaluation.audit.AuditObjectType;
import com.example.one_stop_network.evaluation.audit.AuditOperation;
import com.example.one_stop_network.evaluation.audit.EvaluationAuditService;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 管理员把学生 / 教师账号重置为初始密码（默认 123456）。
 *
 * <p>重置后账号带“必须修改密码”标记，下次登录会被强制要求修改。
 * 不能重置当前登录账号自身与管理类账号，避免误操作锁死管理员。</p>
 */
@Service
public class PasswordResetService {

    public record ResetView(Long userId, String username, String displayName, boolean mustChangePassword) {}

    private final EvaluationStudentRepository students;
    private final TeacherProfileRepository teachers;
    private final UserRepository users;
    private final AuthService authService;
    private final EvaluationAccess access;
    private final EvaluationAuditService auditLog;

    @Value("${evaluation.roster.default-password:123456}")
    private String initialPassword = "123456";

    public PasswordResetService(EvaluationStudentRepository students, TeacherProfileRepository teachers,
                                UserRepository users, AuthService authService, EvaluationAccess access,
                                EvaluationAuditService auditLog) {
        this.students = students; this.teachers = teachers; this.users = users;
        this.authService = authService; this.access = access; this.auditLog = auditLog;
    }

    @Transactional
    public ResetView resetStudent(Long studentId) {
        access.requireAdmin();
        EvaluationStudent student = students.findById(studentId)
                .orElseThrow(() -> BizException.notFound("学生"));
        User user = users.findById(student.getUserId())
                .orElseThrow(() -> BizException.notFound("学生账号"));
        return reset(user, AuditObjectType.STUDENT, student.getId(), student.getStudentNumber());
    }

    @Transactional
    public ResetView resetTeacher(Long teacherId) {
        access.requireAdmin();
        TeacherProfile teacher = teachers.findById(teacherId)
                .orElseThrow(() -> BizException.notFound("教师"));
        User user = users.findById(teacher.getUserId())
                .orElseThrow(() -> BizException.notFound("教师账号"));
        return reset(user, AuditObjectType.TEACHER, teacher.getId(), teacher.getEmployeeNo());
    }

    private ResetView reset(User user, AuditObjectType objectType, Long objectId, String accountLabel) {
        var current = access.current();
        if (user.getId() != null && user.getId().equals(current.id()))
            throw BizException.badRequest("不能重置当前登录账号自身的密码");
        String authorities = user.getAuthorities();
        if (authorities != null && (authorities.contains("ROLE_ADMIN") || authorities.contains("ROLE_SUPER_ADMIN")))
            throw BizException.forbidden("管理员/超管账号不能用初始密码重置");
        String initial = initialPassword == null || initialPassword.isBlank() ? "123456" : initialPassword.trim();
        authService.resetToInitialPassword(user, initial);
        auditLog.record(AuditEntry.of(AuditOperation.PASSWORD_RESET)
                .object(objectType, objectId)
                .reason("管理员将账号重置为初始密码，下次登录须修改")
                .remark("账号=" + accountLabel + "；姓名=" + user.getDisplayName()));
        return new ResetView(user.getId(), user.getUsername(), user.getDisplayName(), true);
    }
}
