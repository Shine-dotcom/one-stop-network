package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.*;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationSubmissionRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * 网页端手动新增 / 编辑学生（单条录入）。
 *
 * <p>与 Excel 批量导入使用同一套字段与校验规则：学号唯一且格式合法、必填项非空、
 * 学院/专业/班级必须是字典项。手动新增同样会创建登录账号（账号=学号）与默认
 * “普通学生”角色，后期角色等级由辅导员/超管调整。</p>
 *
 * <p>与导入的区别：单条校验不通过直接返回 400 并列出全部原因，不做“先预览再确认”，
 * 也不会创建导入批次；所有动作写入结构化审计日志。</p>
 */
@Service
public class StudentManualService {

    private static final java.util.regex.Pattern STUDENT_NUMBER =
            java.util.regex.Pattern.compile("[0-9A-Za-z]{4,20}");
    private static final java.util.regex.Pattern PHONE = java.util.regex.Pattern.compile("1[3-9]\\d{9}");

    public record ManualInput(String studentNumber, String studentName, String gender, String college,
                              String major, String className, Integer enrollmentYear, String phone,
                              String remark) {}

    public record StudentView(Long id, Long userId, String studentNumber, String studentName, String gender,
                              String college, String major, String className, Integer enrollmentYear,
                              String phone, boolean graduatedFrozen, boolean rosterActive, boolean canEdit) {}

    private final EvaluationStudentRepository students;
    private final EvaluationSubmissionRepository submissions;
    private final UserRepository users;
    private final StudentOrgUnitRepository orgUnits;
    private final StudentRoleService roleService;
    private final EvaluationAccess access;
    private final EvaluationAuditService auditLog;
    private final PasswordEncoder passwordEncoder;

    @Value("${evaluation.roster.default-password:123456}")
    private String defaultPassword = "123456";

    public StudentManualService(EvaluationStudentRepository students, EvaluationSubmissionRepository submissions,
                                UserRepository users, StudentOrgUnitRepository orgUnits,
                                StudentRoleService roleService, EvaluationAccess access,
                                EvaluationAuditService auditLog, PasswordEncoder passwordEncoder) {
        this.students = students; this.submissions = submissions; this.users = users; this.orgUnits = orgUnits;
        this.roleService = roleService; this.access = access; this.auditLog = auditLog;
        this.passwordEncoder = passwordEncoder;
    }

    /** 网页端手动新增：创建账号 + 学生档案 + 默认角色，三条记录在同一事务内。 */
    @Transactional
    public StudentView create(ManualInput input) {
        access.requireAdmin();
        HumanProfile profile = validate(input);
        if (students.findByStudentNumber(profile.studentNumber()).isPresent())
            throw BizException.conflict("学号已存在：" + profile.studentNumber() + "，请直接编辑该学生档案");
        if (users.findByUsername(profile.studentNumber()).isPresent())
            throw BizException.conflict("学号 " + profile.studentNumber() + " 已被其他账号占用，无法创建学生账号");

        User user = new User();
        user.setUsername(profile.studentNumber());
        user.setPassword(passwordEncoder.encode(initialPassword()));
        // 初始密码由系统下发：首次登录必须修改后才能进入业务页面（服务端同样拦截）。
        user.setMustChangePassword(true);
        user.setDisplayName(profile.studentName());
        // 账号权限取自“普通学生”角色定义（全部默认功能）。
        user.setAuthorities(roleService.defaultAuthorities());
        user.setEnabled(true);
        user = users.save(user);

        EvaluationStudent student = new EvaluationStudent();
        student.setUserId(user.getId());
        student.setStudentNumber(profile.studentNumber());
        apply(student, profile);
        student.setRosterActive(true);
        student = students.save(student);

        roleService.initializeDefaultPermissions(student);
        auditLog.record(AuditEntry.of(AuditOperation.CREATE_STUDENT)
                .object(AuditObjectType.STUDENT, student.getId())
                .student(student.getId())
                .after(AuditSnapshots.json(AuditSnapshots.student(student)))
                .reason("管理员在网页端手动新增学生")
                .remark(remarkText(input.remark())));
        return view(student);
    }

    /** 网页端编辑学生档案：学号与关联账号不可更换；已有申报的学生不允许改班级。 */
    @Transactional
    public StudentView update(Long id, ManualInput input) {
        access.requireAdmin();
        EvaluationStudent student = student(id);
        if (student.isGraduatedFrozen())
            throw BizException.conflict("毕业冻结学生不可编辑，请先解冻后再修改档案");
        HumanProfile profile = validate(input);
        if (!Objects.equals(student.getStudentNumber(), profile.studentNumber()))
            throw BizException.badRequest("学号不可修改；如需更换学号请新建档案并冻结原档案");

        String classError = classChangeError(student, profile.className());
        if (classError != null) throw BizException.conflict(classError);

        var before = AuditSnapshots.student(student);
        String previousName = users.findById(student.getUserId()).map(User::getDisplayName).orElse(null);
        apply(student, profile);
        students.save(student);

        users.findById(student.getUserId()).ifPresent(user -> {
            if (!Objects.equals(user.getDisplayName(), profile.studentName())) {
                user.setDisplayName(profile.studentName());
                users.save(user);
            }
        });
        roleService.initializeDefaultPermissions(student);

        var after = AuditSnapshots.student(student);
        auditLog.record(AuditEntry.of(AuditOperation.UPDATE_STUDENT)
                .object(AuditObjectType.STUDENT, student.getId())
                .student(student.getId())
                .before(AuditSnapshots.json(before))
                .after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason("管理员在网页端编辑学生档案")
                .remark(remarkText(input.remark(), previousName == null ? null : "原名=" + previousName)));
        return view(student);
    }

    /* ---------------- 内部 ---------------- */

    /** 与批量导入完全一致的字段校验：必填、格式、字典项。 */
    private HumanProfile validate(ManualInput input) {
        if (input == null) throw BizException.badRequest("学生信息不能为空");
        List<String> errors = new ArrayList<>();

        String number = trim(input.studentNumber());
        if (number.isEmpty()) errors.add("学号不能为空");
        else if (!STUDENT_NUMBER.matcher(number).matches()) errors.add("学号格式不合法（4~20 位字母或数字）");

        String name = trim(input.studentName());
        if (name.isEmpty()) errors.add("姓名不能为空");
        else if (name.length() > 64) errors.add("姓名超出长度限制");

        String gender = trim(input.gender());
        if (gender.isEmpty()) errors.add("性别不能为空");
        else if (!"男".equals(gender) && !"女".equals(gender)) errors.add("性别只能填写“男”或“女”");

        String college = trim(input.college());
        String major = trim(input.major());
        String className = trim(input.className());
        if (college.isEmpty()) errors.add("学院不能为空");
        if (major.isEmpty()) errors.add("专业不能为空");
        if (className.isEmpty()) errors.add("班级不能为空");
        if (college.length() > 128 || major.length() > 128 || className.length() > 128)
            errors.add("学院/专业/班级超出长度限制");

        Integer year = input.enrollmentYear();
        if (year == null) errors.add("入学年份不能为空");
        else if (year < 1900 || year > 2100) errors.add("入学年份应在 1900~2100 之间");

        String phone = trim(input.phone());
        if (!phone.isEmpty() && !PHONE.matcher(phone).matches())
            errors.add("联系电话格式不正确（11 位手机号），或留空");

        if (errors.isEmpty()) {
            List<StudentOrgUnit> units = orgUnits.findByEnabledTrueOrderByCollegeAscMajorAscClassNameAsc();
            boolean collegeExists = units.stream().anyMatch(unit -> unit.getCollege().equals(college));
            boolean majorExists = units.stream()
                    .anyMatch(unit -> unit.getCollege().equals(college) && unit.getMajor().equals(major));
            boolean classExists = units.stream().anyMatch(unit -> unit.getCollege().equals(college)
                    && unit.getMajor().equals(major) && unit.getClassName().equals(className));
            if (!collegeExists) errors.add("学院不存在：" + college);
            else if (!majorExists) errors.add("专业不存在：" + major);
            else if (!classExists) errors.add("班级不存在：" + className);
        }
        if (!errors.isEmpty()) throw BizException.badRequest(String.join("；", errors));

        return new HumanProfile(number, name, gender, college, major, className, year, phone.isEmpty() ? null : phone);
    }

    private record HumanProfile(String studentNumber, String studentName, String gender, String college,
                                String major, String className, Integer enrollmentYear, String phone) {}

    private static void apply(EvaluationStudent student, HumanProfile profile) {
        student.setStudentNumber(profile.studentNumber());
        student.setGender(profile.gender());
        student.setCollege(profile.college());
        student.setMajor(profile.major());
        student.setClassName(profile.className());
        student.setEnrollmentYear(profile.enrollmentYear());
        student.setPhone(profile.phone());
    }

    /** 已有申报的学生不能改班级：申报记录绑定原班级的申报周期，换班会导致口径不一致。 */
    private String classChangeError(EvaluationStudent student, String newClassName) {
        if (newClassName == null || Objects.equals(student.getClassName(), newClassName)) return null;
        long count = submissions.countActiveByStudentId(student.getId());
        if (count > 0)
            return "该生已有 " + count + " 条申报记录，不能更换班级（" + student.getClassName() + " → "
                    + newClassName + "），请先处理申报记录";
        return null;
    }

    private StudentView view(EvaluationStudent student) {
        String name = users.findById(student.getUserId()).map(User::getDisplayName).orElse(null);
        return new StudentView(student.getId(), student.getUserId(), student.getStudentNumber(), name,
                student.getGender(), student.getCollege(), student.getMajor(), student.getClassName(),
                student.getEnrollmentYear(), student.getPhone(), student.isGraduatedFrozen(),
                student.isRosterActive(), access.admin());
    }

    private EvaluationStudent student(Long id) {
        if (id == null) throw BizException.badRequest("学生ID不能为空");
        return students.findById(id).orElseThrow(() -> BizException.notFound("学生"));
    }

    private static String remarkText(String... parts) {
        List<String> values = new ArrayList<>();
        for (String part : parts) if (part != null && !part.isBlank()) values.add(part.strip());
        if (values.isEmpty()) return null;
        String text = String.join("；", values);
        return text.length() > 2000 ? text.substring(0, 2000) : text;
    }

    /** 初始密码：默认 123456，可通过 evaluation.roster.default-password 覆盖；纯空白视为未配置。 */
    private String initialPassword() {
        return defaultPassword == null || defaultPassword.isBlank() ? "123456" : defaultPassword.trim();
    }

    private static String trim(String value) {
        return value == null ? "" : value.strip();
    }
}
