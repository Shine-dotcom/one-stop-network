package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.*;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Pattern;

/**
 * 师生档案中的教师部分：手动新增 / 编辑 / 停用教师档案。
 *
 * <p>与教师名单导入共用字段与校验（工号唯一、必填、性别、手机号、邮箱）。
 * 新增时同步创建登录账号（账号=工号，角色为普通老师）与教师档案；
 * 所有动作写入结构化审计日志（对象类型 TEACHER）。</p>
 */
@Service
public class TeacherProfileService {

    private static final Pattern EMPLOYEE_NO = Pattern.compile("[0-9A-Za-z-]{3,20}");
    private static final Pattern PHONE = Pattern.compile("1[3-9]\\d{9}");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[A-Za-z]{2,}");

    public record TeacherInput(String employeeNo, String name, String gender, String college, String title,
                               String position, String phone, String email, String remark,
                               List<String> roles, List<String> classNames) {
        /** 兼容旧调用方：不显式指定角色时按普通老师处理（导入路径由职务自动识别）。 */
        public TeacherInput(String employeeNo, String name, String gender, String college, String title,
                            String position, String phone, String email, String remark) {
            this(employeeNo, name, gender, college, title, position, phone, email, remark, null, null);
        }
    }

    public record TeacherView(Long id, Long userId, String employeeNo, String name, String gender, String college,
                              String title, String position, String phone, String email, boolean rosterActive,
                              boolean accountEnabled, List<String> authorities,
                              List<String> roles, List<String> roleLabels, List<String> classNames,
                              String updatedAt, boolean canEdit) {}

    private final TeacherProfileRepository teachers;
    private final UserRepository users;
    private final TeacherClassBindingRepository bindings;
    private final StudentOrgUnitRepository orgUnits;
    private final EvaluationAccess access;
    private final EvaluationAuditService auditLog;
    private final PasswordEncoder passwordEncoder;

    @Value("${evaluation.roster.default-password:123456}")
    private String defaultPassword = "123456";

    public TeacherProfileService(TeacherProfileRepository teachers, UserRepository users,
                                 TeacherClassBindingRepository bindings, StudentOrgUnitRepository orgUnits,
                                 EvaluationAccess access, EvaluationAuditService auditLog,
                                 PasswordEncoder passwordEncoder) {
        this.teachers = teachers; this.users = users; this.bindings = bindings; this.orgUnits = orgUnits;
        this.access = access; this.auditLog = auditLog; this.passwordEncoder = passwordEncoder;
    }

    /** 师生档案列表：管理员可看全部，老师本人可看自己的档案。 */
    @Transactional(readOnly = true)
    public List<TeacherView> list() {
        var current = access.current();
        if (access.admin()) {
            return teachers.findAllByOrderByEmployeeNoAsc().stream().map(this::view).toList();
        }
        return teachers.findByUserId(current.id()).map(item -> List.of(view(item))).orElse(List.of());
    }

    @Transactional(readOnly = true)
    public TeacherView detail(Long id) {
        TeacherProfile profile = teacher(id);
        access.requireReadable(profile.getUserId());
        return view(profile);
    }

    @Transactional
    public TeacherView create(TeacherInput input) {
        access.requireAdmin();
        HumanProfile profile = validate(input);
        if (teachers.existsByEmployeeNo(profile.employeeNo()))
            throw BizException.conflict("工号已存在：" + profile.employeeNo() + "，请直接编辑该教师档案");
        if (users.findByUsername(profile.employeeNo()).isPresent())
            throw BizException.conflict("工号 " + profile.employeeNo() + " 已被其他账号占用，无法创建教师账号");

        // 角色由角色管理显式传入；未传时默认普通老师（批量导入才按职务自动识别）。
        Set<TeacherRole> roles = input.roles() == null || input.roles().isEmpty()
                ? Set.of(TeacherRole.TEACHER) : TeacherRole.parseAll(input.roles());
        List<String> classes = roles.contains(TeacherRole.HEAD_TEACHER)
                ? validateClassNames(input.classNames()) : List.of();
        User user = new User();
        user.setUsername(profile.employeeNo());
        user.setPassword(passwordEncoder.encode(initialPassword()));
        // 初始密码由系统下发：首次登录必须修改后才能进入业务页面（服务端同样拦截）。
        user.setMustChangePassword(true);
        user.setDisplayName(profile.name());
        user.setAuthorities(TeacherRole.authoritiesCsv(roles));
        user.setEnabled(true);
        user = users.save(user);
        saveBindings(user.getId(), classes);

        TeacherProfile teacher = new TeacherProfile();
        teacher.setUserId(user.getId());
        teacher.setEmployeeNo(profile.employeeNo());
        apply(teacher, profile);
        teacher.setRosterActive(true);
        teacher = teachers.save(teacher);

        auditLog.record(AuditEntry.of(AuditOperation.CREATE_TEACHER)
                .object(AuditObjectType.TEACHER, teacher.getId())
                .after(AuditSnapshots.json(snapshot(teacher)))
                .reason("管理员在网页端手动新增教师")
                .remark(remark(input.remark(), roleNote(roles, classes))));
        return view(teacher);
    }

    @Transactional
    public TeacherView update(Long id, TeacherInput input) {
        access.requireAdmin();
        TeacherProfile teacher = teacher(id);
        HumanProfile profile = validate(input);
        if (!Objects.equals(teacher.getEmployeeNo(), profile.employeeNo()))
            throw BizException.badRequest("工号不可修改；如需更换工号请新建档案并停用原档案");

        var before = snapshot(teacher);
        apply(teacher, profile);
        teachers.save(teacher);
        String roleNote = syncRoles(teacher.getUserId(), input.roles(), input.classNames());
        users.findById(teacher.getUserId()).ifPresent(user -> {
            if (!Objects.equals(user.getDisplayName(), profile.name())) {
                user.setDisplayName(profile.name());
                users.save(user);
            }
        });
        var after = snapshot(teacher);
        auditLog.record(AuditEntry.of(AuditOperation.UPDATE_TEACHER)
                .object(AuditObjectType.TEACHER, teacher.getId())
                .before(AuditSnapshots.json(before))
                .after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason("管理员在网页端编辑教师档案")
                .remark(remark(input.remark(), roleNote)));
        return view(teacher);
    }

    /**
     * 调整教师角色（可多选叠加）与班主任绑定班级。
     *
     * <p>同步账号 authorities（保留管理员等其它身份）、重写班级绑定并写入审计日志；
     * 只有管理员与超管可调用，避免辅导员/班主任自行扩权。</p>
     */
    @Transactional
    public TeacherView changeRoles(Long id, List<String> roleCodes, List<String> classNames, String reason) {
        access.requireAdmin();
        TeacherProfile teacher = teacher(id);
        Set<TeacherRole> roles = TeacherRole.parseAll(roleCodes);
        List<String> classes = roles.contains(TeacherRole.HEAD_TEACHER)
                ? validateClassNames(classNames) : List.of();

        User user = users.findById(teacher.getUserId())
                .orElseThrow(() -> BizException.conflict("该教师没有关联登录账号，无法调整角色"));
        String beforeAuthorities = user.getAuthorities();
        String merged = TeacherRole.mergeInto(beforeAuthorities, roles);
        List<String> beforeClasses = classNamesOf(user.getId());
        boolean changed = !merged.equals(beforeAuthorities) || !new HashSet<>(beforeClasses).equals(new HashSet<>(classes));

        if (!merged.equals(beforeAuthorities)) {
            user.setAuthorities(merged);
            users.save(user);
        }
        if (!new HashSet<>(beforeClasses).equals(new HashSet<>(classes))) {
            saveBindings(user.getId(), classes);
        }
        if (!changed) return view(teacher);

        auditLog.record(AuditEntry.of(AuditOperation.TEACHER_ROLE_CHANGED)
                .object(AuditObjectType.TEACHER, teacher.getId())
                .before(AuditSnapshots.json(AuditSnapshots.of(
                        "authorities", beforeAuthorities, "classNames", String.join("、", beforeClasses))))
                .after(AuditSnapshots.json(AuditSnapshots.of(
                        "authorities", user.getAuthorities(), "classNames", String.join("、", classes))))
                .changes(AuditSnapshots.diff(
                        AuditSnapshots.of("authorities", beforeAuthorities,
                                "classNames", String.join("、", beforeClasses)),
                        AuditSnapshots.of("authorities", user.getAuthorities(),
                                "classNames", String.join("、", classes))))
                .reason("调整教师角色为“" + roleLabels(roles) + "”"
                        + (classes.isEmpty() ? "" : "，班主任班级：" + String.join("、", classes)))
                .remark(remark(reason)));
        return view(teacher);
    }

    /** 停用/启用教师：只停用账号与在册标记，档案与历史数据保留。 */
    @Transactional
    public TeacherView toggleActive(Long id, boolean active, String reason) {
        access.requireAdmin();
        TeacherProfile teacher = teacher(id);
        var before = snapshot(teacher);
        teacher.setRosterActive(active);
        teacher.setRosterRemovedAt(active ? null : java.time.Instant.now());
        teachers.save(teacher);
        users.findById(teacher.getUserId()).ifPresent(user -> {
            user.setEnabled(active);
            users.save(user);
        });
        var after = snapshot(teacher);
        auditLog.record(AuditEntry.of(active ? AuditOperation.UPDATE_TEACHER : AuditOperation.TEACHER_DISABLED)
                .object(AuditObjectType.TEACHER, teacher.getId())
                .before(AuditSnapshots.json(before))
                .after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason(active ? "恢复教师在册与账号" : "停用教师账号")
                .remark(remark(reason)));
        return view(teacher);
    }

    /* ---------------- 内部 ---------------- */

    /**
     * 编辑档案时同步账号角色与班主任班级（仅当表单显式传了角色）。
     *
     * @return 角色发生变更时返回可写入审计备注的短句，未变更返回 null
     */
    private String syncRoles(Long userId, List<String> roleCodes, List<String> classNames) {
        if (userId == null || roleCodes == null || roleCodes.isEmpty()) return null;
        User user = users.findById(userId).orElse(null);
        if (user == null) return null;
        Set<TeacherRole> roles = TeacherRole.parseAll(roleCodes);
        List<String> classes = roles.contains(TeacherRole.HEAD_TEACHER)
                ? validateClassNames(classNames) : List.of();
        String before = user.getAuthorities();
        String after = TeacherRole.mergeInto(before, roles);
        boolean roleChanged = !after.equals(before);
        boolean classChanged = !new HashSet<>(classNamesOf(userId)).equals(new HashSet<>(classes));
        if (!roleChanged && !classChanged) return null;
        if (roleChanged) {
            user.setAuthorities(after);
            users.save(user);
        }
        if (classChanged) saveBindings(userId, classes);
        return roleNote(roles, classes);
    }

    /** 校验班级名称：必须来自学生名单的学院/专业/班级字典，避免手输错别字导致权限落空。 */
    private List<String> validateClassNames(List<String> input) {
        if (input == null || input.isEmpty())
            throw BizException.badRequest("班主任必须至少绑定一个班级");
        Set<String> allowed = orgUnits.findAll().stream()
                .map(StudentOrgUnit::getClassName)
                .filter(Objects::nonNull)
                .map(String::strip)
                .filter(item -> !item.isEmpty())
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        LinkedHashSet<String> classes = new LinkedHashSet<>();
        for (String value : input) {
            if (value == null || value.isBlank()) continue;
            String name = value.strip();
            if (!allowed.contains(name))
                throw BizException.badRequest("班级不存在：" + name + "，请先在学生名单/组织字典中维护该班级");
            classes.add(name);
        }
        if (classes.isEmpty()) throw BizException.badRequest("班主任必须至少绑定一个班级");
        return List.copyOf(classes);
    }

    /** 重写班主任班级绑定；非班主任传空列表即清空。 */
    private void saveBindings(Long userId, List<String> classNames) {
        if (userId == null) return;
        bindings.deleteByUserId(userId);
        if (classNames == null) return;
        for (String className : classNames) {
            TeacherClassBinding binding = new TeacherClassBinding();
            binding.setUserId(userId);
            binding.setClassName(className);
            bindings.save(binding);
        }
    }

    private List<String> classNamesOf(Long userId) {
        if (userId == null) return List.of();
        return bindings.findByUserIdOrderByClassNameAsc(userId).stream()
                .map(TeacherClassBinding::getClassName).toList();
    }

    private static String roleNote(Collection<TeacherRole> roles, List<String> classes) {
        String label = roleLabels(roles);
        return classes.isEmpty() ? "角色=" + label : "角色=" + label + "；班主任班级=" + String.join("、", classes);
    }

    private static String roleLabels(Collection<TeacherRole> roles) {
        return Arrays.stream(TeacherRole.values())
                .filter(roles::contains)
                .map(TeacherRole::getLabel)
                .collect(java.util.stream.Collectors.joining("、"));
    }

    private HumanProfile validate(TeacherInput input) {
        if (input == null) throw BizException.badRequest("教师信息不能为空");
        List<String> errors = new ArrayList<>();

        String no = trim(input.employeeNo());
        if (no.isEmpty()) errors.add("工号不能为空");
        else if (!EMPLOYEE_NO.matcher(no).matches()) errors.add("工号格式不合法（3~20 位字母、数字或短横线）");

        String name = trim(input.name());
        if (name.isEmpty()) errors.add("姓名不能为空");
        else if (name.length() > 64) errors.add("姓名超出长度限制");

        String gender = trim(input.gender());
        if (gender.isEmpty()) errors.add("性别不能为空");
        else if (!"男".equals(gender) && !"女".equals(gender)) errors.add("性别只能填写“男”或“女”");

        String college = trim(input.college());
        if (college.isEmpty()) errors.add("学院不能为空");
        else if (college.length() > 128) errors.add("学院超出长度限制");

        String title = trim(input.title());
        String position = trim(input.position());
        if (title.length() > 64) errors.add("职称超出长度限制");
        if (position.length() > 64) errors.add("职务超出长度限制");

        String phone = trim(input.phone());
        if (!phone.isEmpty() && !PHONE.matcher(phone).matches())
            errors.add("联系电话格式不正确（11 位手机号），或留空");
        String email = trim(input.email());
        if (!email.isEmpty() && !EMAIL.matcher(email).matches()) errors.add("邮箱格式不正确，或留空");

        if (!errors.isEmpty()) throw BizException.badRequest(String.join("；", errors));
        return new HumanProfile(no, name, gender, college, title.isEmpty() ? null : title,
                position.isEmpty() ? null : position, phone.isEmpty() ? null : phone, email.isEmpty() ? null : email);
    }

    private record HumanProfile(String employeeNo, String name, String gender, String college, String title,
                                String position, String phone, String email) {}

    private static void apply(TeacherProfile teacher, HumanProfile profile) {
        teacher.setEmployeeNo(profile.employeeNo());
        teacher.setName(profile.name());
        teacher.setGender(profile.gender());
        teacher.setCollege(profile.college());
        teacher.setTitle(profile.title());
        teacher.setPosition(profile.position());
        teacher.setPhone(profile.phone());
        teacher.setEmail(profile.email());
    }

    static LinkedHashMap<String, String> snapshot(TeacherProfile teacher) {
        if (teacher == null) return AuditSnapshots.of();
        return AuditSnapshots.of(
                "id", teacher.getId(),
                "userId", teacher.getUserId(),
                "employeeNo", teacher.getEmployeeNo(),
                "name", teacher.getName(),
                "gender", teacher.getGender(),
                "college", teacher.getCollege(),
                "title", teacher.getTitle(),
                "position", teacher.getPosition(),
                "phone", teacher.getPhone(),
                "email", teacher.getEmail(),
                "rosterActive", teacher.isRosterActive());
    }

    private TeacherView view(TeacherProfile teacher) {
        User user = users.findById(teacher.getUserId()).orElse(null);
        List<String> authorities = user == null || user.getAuthorities() == null ? List.of()
                : Arrays.stream(user.getAuthorities().split(",")).map(String::strip)
                        .filter(item -> !item.isEmpty()).toList();
        Set<TeacherRole> roles = TeacherRole.ofAuthorities(authorities);
        return new TeacherView(teacher.getId(), teacher.getUserId(), teacher.getEmployeeNo(), teacher.getName(),
                teacher.getGender(), teacher.getCollege(), teacher.getTitle(), teacher.getPosition(),
                teacher.getPhone(), teacher.getEmail(), teacher.isRosterActive(),
                user != null && Boolean.TRUE.equals(user.getEnabled()), authorities,
                roles.stream().map(TeacherRole::getCode).toList(),
                roles.stream().map(TeacherRole::getLabel).toList(),
                classNamesOf(teacher.getUserId()),
                teacher.getUpdatedAt() == null ? null : teacher.getUpdatedAt().toString(), access.admin());
    }

    private TeacherProfile teacher(Long id) {
        if (id == null) throw BizException.badRequest("教师ID不能为空");
        return teachers.findById(id).orElseThrow(() -> BizException.notFound("教师"));
    }

    private static String remark(String... parts) {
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
