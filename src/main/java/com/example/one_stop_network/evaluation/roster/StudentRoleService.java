package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.*;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 学生角色与权限等级。
 *
 * <p>学生名单一经导入即创建角色（默认“普通学生”）；后期进入班委、院学生会、校学生会等
 * 由辅导员（管理员）或超管在管理端调整等级。等级变更会同步账号 authority 并写入审计日志，
 * 学生本人只能查看，不能自行提升。</p>
 */
@Service
public class StudentRoleService {

    /** 学生角色相关 authority，调整等级时整体替换，避免残留旧等级权限。 */
    private static final Set<String> STUDENT_AUTHORITIES = Set.of(
            "ROLE_STUDENT", "ROLE_CLASS_COMMITTEE", "ROLE_STUDENT_UNION", "ROLE_SCHOOL_UNION");

    public record RoleOption(String code, String label, int level, List<String> authorities) {
        static RoleOption of(StudentRoleLevel level) {
            return new RoleOption(level.getCode(), level.getLabel(), level.getLevel(), level.getAuthorities());
        }
    }

    public record RoleView(Long studentId, String studentNumber, String studentName, String roleCode,
                           String roleLabel, int level, List<String> authorities, String remark,
                           Instant updatedAt, String updatedByName, boolean canEdit, List<RoleOption> options) {}

    private final StudentRoleRepository roles;
    private final EvaluationStudentRepository students;
    private final UserRepository users;
    private final EvaluationAccess access;
    private final EvaluationAuditService auditLog;

    public StudentRoleService(StudentRoleRepository roles, EvaluationStudentRepository students,
                              UserRepository users, EvaluationAccess access,
                              EvaluationAuditService auditLog) {
        this.roles = roles; this.students = students; this.users = users;
        this.access = access; this.auditLog = auditLog;
    }

    /**
     * “普通学生”的默认权限串（即全部默认功能）：账号创建时统一从这里取，
     * 避免各处硬编码 authorities 与角色定义漂移。
     */
    public String defaultAuthorities() {
        return String.join(",", StudentRoleLevel.STUDENT.getAuthorities());
    }

    /** 导入新学生时调用：没有角色则创建默认等级，已有则原样返回（导入不降级）。 */
    @Transactional
    public StudentRole ensureDefault(EvaluationStudent student) {
        return roles.findByStudentId(student.getId()).orElseGet(() -> {
            StudentRole role = new StudentRole();
            role.setStudentId(student.getId());
            role.setStudentNumber(student.getStudentNumber());
            role.setRoleCode(StudentRoleLevel.STUDENT.getCode());
            role.setRoleLevel(StudentRoleLevel.STUDENT.getLevel());
            role.setAuthorities(defaultAuthorities());
            role.setEnabled(true);
            role.setRemark("名单导入时自动创建");
            role.setUpdatedByName("系统");
            return roles.save(role);
        });
    }

    /**
     * 导入/补录学生时调用：确保账号拥有“普通学生”的全部默认权限。
     *
     * <p>先补建角色记录，再把账号 authorities 与角色定义对齐（保留管理员/教师等非学生身份）；
     * 已升级为班委/学生会的学生不会被降级——只按当前角色补齐权限。</p>
     */
    @Transactional
    public void initializeDefaultPermissions(EvaluationStudent student) {
        StudentRole role = ensureDefault(student);
        StudentRoleLevel level = StudentRoleLevel.ofLevel(role.getRoleLevel());
        String expected = mergeAuthorities(currentAuthorities(student.getUserId()), level);
        users.findById(student.getUserId()).ifPresent(user -> {
            if (!expected.equals(user.getAuthorities())) {
                user.setAuthorities(expected);
                users.save(user);
            }
        });
    }

    private String currentAuthorities(Long userId) {
        if (userId == null) return null;
        return users.findById(userId).map(User::getAuthorities).orElse(null);
    }

    /** 撤销导入时使用：找出该学生的角色记录。 */
    @Transactional(readOnly = true)
    public StudentRole findByStudentId(Long studentId) {
        return roles.findByStudentId(studentId).orElse(null);
    }

    /** 撤销导入时使用：学生账号被删除前先删角色，避免遗留孤儿角色。 */
    @Transactional
    public void delete(StudentRole role) {
        if (role != null) roles.delete(role);
    }

    @Transactional(readOnly = true)
    public RoleView view(Long studentId) {
        EvaluationStudent student = student(studentId);
        access.requireReadable(student.getUserId());
        StudentRole role = roles.findByStudentId(studentId).orElse(null);
        return view(student, role);
    }

    @Transactional(readOnly = true)
    public List<RoleView> all() {
        access.requireStudentRoleAdmin();
        Map<Long, StudentRole> byStudent = roles.findAll().stream()
                .collect(Collectors.toMap(StudentRole::getStudentId, item -> item, (a, b) -> a));
        return students.findAll().stream()
                .map(student -> view(student, byStudent.get(student.getId())))
                .toList();
    }

    /**
     * 调整学生角色权限等级：仅辅导员（管理员/辅导员权限）与超管可调用。
     * 学生本人、普通老师、校领导都不能通过任何接口修改自己的等级。
     */
    @Transactional
    public RoleView update(Long studentId, String roleCode, String remark) {
        access.requireStudentRoleAdmin();
        EvaluationStudent student = student(studentId);
        StudentRoleLevel target = StudentRoleLevel.parse(roleCode);
        String note = remark == null ? null : remark.strip();
        if (note != null && note.length() > 500) throw BizException.badRequest("备注不能超过 500 字");

        StudentRole role = roles.findByStudentId(studentId).orElse(null);
        LinkedHashMap<String, String> beforeMap = role == null ? null : snapshot(role);
        if (role == null) {
            role = new StudentRole();
            role.setStudentId(studentId);
            role.setStudentNumber(student.getStudentNumber());
        } else {
            role.setStudentNumber(student.getStudentNumber());
        }
        role.setRoleCode(target.getCode());
        role.setRoleLevel(target.getLevel());
        role.setAuthorities(String.join(",", target.getAuthorities()));
        role.setEnabled(true);
        if (note != null && !note.isBlank()) role.setRemark(note);
        role.setUpdatedAt(Instant.now());
        var actor = access.current();
        role.setUpdatedBy(actor.id());
        role.setUpdatedByName(actor.name());
        roles.save(role);

        // 同步账号权限：整体替换学生相关 authority，保留管理员/教师等其他身份。
        User user = users.findById(student.getUserId()).orElse(null);
        if (user != null) {
            String merged = mergeAuthorities(user.getAuthorities(), target);
            if (!merged.equals(user.getAuthorities())) {
                user.setAuthorities(merged);
                users.save(user);
            }
        }
        String after = AuditSnapshots.json(snapshot(role));
        auditLog.record(AuditEntry.of(AuditOperation.UPDATE_ROLE)
                .object(AuditObjectType.USER_ROLE, studentId)
                .student(studentId)
                .before(beforeMap == null ? null : AuditSnapshots.json(beforeMap))
                .after(after)
                .changes(AuditSnapshots.diff(beforeMap == null ? Map.of() : beforeMap, snapshot(role)))
                .reason("调整学生角色权限等级为“" + target.getLabel() + "”")
                .remark(note));
        return view(student, role);
    }

    private static LinkedHashMap<String, String> snapshot(StudentRole role) {
        return AuditSnapshots.of(
                "studentId", role.getStudentId(),
                "studentNumber", role.getStudentNumber(),
                "roleCode", role.getRoleCode(),
                "roleLevel", role.getRoleLevel(),
                "authorities", role.getAuthorities(),
                "remark", role.getRemark());
    }

    private static String mergeAuthorities(String existing, StudentRoleLevel target) {
        Set<String> merged = new TreeSet<>();
        if (existing != null) {
            for (String item : existing.split(",")) {
                String value = item.strip();
                if (value.isEmpty() || STUDENT_AUTHORITIES.contains(value)) continue;
                merged.add(value);
            }
        }
        merged.addAll(target.getAuthorities());
        return String.join(",", merged);
    }

    private RoleView view(EvaluationStudent student, StudentRole role) {
        StudentRoleLevel level = role == null
                ? StudentRoleLevel.STUDENT
                : StudentRoleLevel.ofLevel(role.getRoleLevel());
        List<String> authorities = role == null ? level.getAuthorities() : split(role.getAuthorities());
        boolean canEdit = access.studentRoleAdmin();
        return new RoleView(student.getId(), student.getStudentNumber(),
                resolveName(student), role == null ? level.getCode() : role.getRoleCode(),
                role == null ? level.getLabel() : level.getLabel(), level.getLevel(), authorities,
                role == null ? null : role.getRemark(), role == null ? null : role.getUpdatedAt(),
                role == null ? null : role.getUpdatedByName(), canEdit,
                Arrays.stream(StudentRoleLevel.values()).map(RoleOption::of).toList());
    }

    private String resolveName(EvaluationStudent student) {
        return users.findById(student.getUserId()).map(User::getDisplayName).orElse(null);
    }

    private static List<String> split(String authorities) {
        if (authorities == null || authorities.isBlank()) return List.of();
        return Arrays.stream(authorities.split(",")).map(String::strip)
                .filter(item -> !item.isEmpty()).toList();
    }

    private EvaluationStudent student(Long studentId) {
        if (studentId == null) throw BizException.badRequest("学生ID不能为空");
        return students.findById(studentId).orElseThrow(() -> BizException.notFound("学生"));
    }
}
