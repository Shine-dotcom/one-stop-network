package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.*;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationSubmissionRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 学生信息批量导入（Excel）。
 *
 * <p>流程严格区分“校验”与“入库”：</p>
 * <ol>
 *   <li>上传 → 逐行解析与校验（表头固定、必填、学号格式、字典项、学号冲突），
 *       结果保存为待确认批次，返回总行数、成功/失败行数与逐行错误明细；</li>
 *   <li>管理员确认 → 全部行通过才写入用户、学生档案与角色；失败行不入库；</li>
 *   <li>重复确认同一批次幂等返回已入库结果，不会重复写入；</li>
 *   <li>全量覆盖必须二次确认，名单外学生被移出在册但保留成绩与历史申报。</li>
 * </ol>
 *
 * <p>导入会同时创建登录账号（账号=学号）与默认“普通学生”角色，
 * 后续角色等级由辅导员/超管调整。</p>
 */
@Service
public class StudentRosterService {

    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
    private static final int MAX_LIST = 100;
    private static final int MAX_DETAIL_ROWS = 2000;
    private static final int MAX_ERROR_SUMMARY = 4000;
    private static final Pattern PHONE = Pattern.compile("1[3-9]\\d{9}");

    public record RowView(int rowNumber, String studentNumber, String studentName, String gender, String college,
                          String major, String className, String enrollmentYear, String phone,
                          String action, String actionLabel, String error, Long matchedStudentId) {}

    public record RemovalView(Long studentId, String studentNumber, String studentName, String className) {}

    public record BatchView(Long id, String originalFilename, String fileSha256, long fileSize, String mode,
                            String modeLabel, String duplicatePolicy, String duplicatePolicyLabel,
                            String status, String statusLabel, int totalRows, int newRows, int updateRows,
                            int skipRows, int errorRows, int removeRows, int createdRows, int updatedRows,
                            int skippedRows, int removedRows, String errorSummary, String note,
                            Long uploadedBy, String uploadedByName, Instant createdAt, Instant confirmedAt,
                            Instant rolledBackAt, String rolledBackByName, String rollbackReason,
                            boolean canRollback, List<RowView> rows) {}

    /** 撤销预检：告诉管理员这次撤销会删多少账号、恢复多少档案、移出多少名学生，以及不能撤销的原因。 */
    public record RollbackImpact(Long batchId, String filename, int deleteAccounts, int revertProfiles,
                                 int removeFromRoster, String blockedReason, boolean canRollback) {}

    public record RollbackResult(BatchView batch, int deletedAccounts, int revertedProfiles, int removedFromRoster) {}

    public record PreviewView(BatchView batch, List<RemovalView> removals) {}

    public record OrgUnitView(String college, String major, String className) {}

    public record DictionaryView(List<CollegeView> colleges) {}
    public record CollegeView(String name, List<MajorView> majors) {}
    public record MajorView(String name, List<String> classes) {}

    private final StudentImportBatchRepository batches;
    private final StudentImportRowRepository rows;
    private final StudentOrgUnitRepository orgUnits;
    private final EvaluationStudentRepository students;
    private final EvaluationSubmissionRepository submissions;
    private final UserRepository users;
    private final StudentRoleService roleService;
    private final StudentImportFileStore fileStore;
    private final EvaluationAccess access;
    private final EvaluationAuditService auditLog;
    private final PasswordEncoder passwordEncoder;
    private final ImportRollbackGuard rollbackGuard;

    @Value("${evaluation.roster.default-password:123456}")
    private String defaultPassword = "123456";

    private final StudentRosterParser parser = new StudentRosterParser();

    public StudentRosterService(StudentImportBatchRepository batches, StudentImportRowRepository rows,
                                StudentOrgUnitRepository orgUnits, EvaluationStudentRepository students,
                                EvaluationSubmissionRepository submissions, UserRepository users,
                                StudentRoleService roleService, StudentImportFileStore fileStore,
                                EvaluationAccess access, EvaluationAuditService auditLog,
                                PasswordEncoder passwordEncoder, ImportRollbackGuard rollbackGuard) {
        this.batches = batches; this.rows = rows; this.orgUnits = orgUnits; this.students = students;
        this.submissions = submissions; this.users = users; this.roleService = roleService;
        this.fileStore = fileStore; this.access = access; this.auditLog = auditLog;
        this.passwordEncoder = passwordEncoder; this.rollbackGuard = rollbackGuard;
    }

    public static byte[] template() {
        return StudentTemplateWriter.template();
    }

    /* ==================== 预览（校验） ==================== */

    @Transactional
    public PreviewView preview(MultipartFile file, String modeValue, String policyValue) {
        access.requireAdmin();
        ImportMode mode = ImportMode.parse(modeValue);
        DuplicatePolicy policy = DuplicatePolicy.parse(policyValue);
        byte[] content = readFile(file);
        String filename = safeFilename(file.getOriginalFilename());
        String sha = fileStore.sha256(content);
        StudentRosterParser.ParsedSheet sheet = parse(content);

        Dictionary dictionary = loadDictionary();
        Map<String, EvaluationStudent> existing = new HashMap<>();
        for (EvaluationStudent student : students.findAll()) existing.put(student.getStudentNumber(), student);

        List<StudentImportRow> saved = new ArrayList<>();
        int newRows = 0, updateRows = 0, skipRows = 0, errorRows = 0;

        for (StudentRosterParser.ParsedRow parsed : sheet.rows()) {
            List<String> errors = new ArrayList<>();
            if (parsed.hasError()) errors.add(parsed.error());
            if (parsed.college() != null && !parsed.college().isEmpty() && !dictionary.colleges().contains(parsed.college()))
                errors.add("学院不存在：" + parsed.college());
            if (!parsed.major().isEmpty() && parsed.college() != null
                    && !dictionary.majors().contains(key(parsed.college(), parsed.major())))
                errors.add("专业不存在：" + parsed.major());
            if (!parsed.className().isEmpty() && !parsed.college().isEmpty() && !parsed.major().isEmpty()
                    && !dictionary.classes().contains(key(parsed.college(), parsed.major(), parsed.className())))
                errors.add("班级不存在：" + parsed.className());

            EvaluationStudent matched = parsed.studentNumber().isEmpty() ? null : existing.get(parsed.studentNumber());
            RowAction action;
            if (!errors.isEmpty()) {
                action = RowAction.ERROR;
            } else if (matched == null) {
                if (users.findByUsername(parsed.studentNumber()).isPresent()) {
                    errors.add("学号已被其他账号占用（用户：" + parsed.studentNumber() + "），请先在用户管理中处理");
                    action = RowAction.ERROR;
                } else {
                    action = RowAction.NEW;
                }
            } else if (!matched.isRosterActive() || policy == DuplicatePolicy.UPDATE) {
                // 已在册学生重新出现在名单中时始终恢复在册；是否需要更新档案由策略决定。
                String classError = policy == DuplicatePolicy.UPDATE
                        ? classChangeError(matched, parsed.className()) : null;
                if (classError != null) {
                    errors.add(classError);
                    action = RowAction.ERROR;
                } else {
                    action = RowAction.UPDATE;
                }
            } else {
                action = RowAction.SKIP;
            }

            switch (action) {
                case NEW -> newRows++;
                case UPDATE -> updateRows++;
                case SKIP -> skipRows++;
                case ERROR -> errorRows++;
            }

            StudentImportRow row = new StudentImportRow();
            row.setRowNumber(parsed.rowNumber());
            row.setStudentNumber(emptyToNull(parsed.studentNumber()));
            row.setStudentName(emptyToNull(parsed.studentName()));
            row.setGender(emptyToNull(parsed.gender()));
            row.setCollege(emptyToNull(parsed.college()));
            row.setMajor(emptyToNull(parsed.major()));
            row.setClassName(emptyToNull(parsed.className()));
            row.setEnrollmentYear(parsed.enrollmentYear() == null ? null : String.valueOf(parsed.enrollmentYear()));
            row.setPhone(emptyToNull(parsed.phone()));
            row.setAction(action);
            row.setError(errors.isEmpty() ? null : String.join("；", errors));
            // NEW 行在入库时才创建档案，这里先记下导入前是否存在同号档案（存在即说明会被复用而非新建）。
            row.setMatchedStudentId(matched == null ? null : matched.getId());
            if (matched != null) snapshotProfile(row, matched);
            saved.add(row);
        }

        List<EvaluationStudent> removals = mode == ImportMode.FULL ? removals(saved, existing) : List.of();

        var actor = access.current();
        StudentImportBatch batch = new StudentImportBatch();
        batch.setOriginalFilename(filename);
        batch.setFileSha256(sha);
        batch.setFileSize(content.length);
        batch.setStoredPath(fileStore.store(sha, content));
        batch.setMode(mode);
        batch.setDuplicatePolicy(policy);
        batch.setStatus(StudentImportStatus.PARSED);
        batch.setTotalRows(saved.size());
        batch.setNewRows(newRows);
        batch.setUpdateRows(updateRows);
        batch.setSkipRows(skipRows);
        batch.setErrorRows(errorRows);
        batch.setRemoveRows(removals.size());
        batch.setErrorSummary(errorSummary(saved));
        batch.setUploadedBy(actor.id());
        batch.setUploadedByName(actor.name());
        batch.setCreatedAt(Instant.now());
        batches.save(batch);

        for (StudentImportRow row : saved) row.setBatchId(batch.getId());
        rows.saveAll(saved);

        return new PreviewView(view(batch, saved),
                removals.stream().map(item -> new RemovalView(item.getId(), item.getStudentNumber(),
                        displayName(item), item.getClassName())).toList());
    }

    /* ==================== 确认入库 ==================== */

    @Transactional
    public BatchView confirm(Long id, boolean confirmFullOverwrite, String note) {
        access.requireAdmin();
        StudentImportBatch batch = batch(id);
        if (batch.getStatus() == StudentImportStatus.CANCELLED)
            throw BizException.badRequest("该导入批次已取消，不能确认；请重新上传名单");
        if (batch.getStatus() == StudentImportStatus.CONFIRMED) {
            // 幂等：重复确认返回已入库结果，不重复写入任何学生。
            return view(batch, rows.findByBatchIdOrderByRowNumberAsc(batch.getId()));
        }
        if (batch.getErrorRows() > 0)
            throw BizException.badRequest("本次导入有 " + batch.getErrorRows()
                    + " 行未通过校验，失败行不会入库；请修正错误后重新上传，全部通过后才能提交");
        if (batch.getMode() == ImportMode.FULL && !confirmFullOverwrite)
            throw BizException.badRequest("全量覆盖会移出名单外的学生，需要二次确认后才能提交");

        List<StudentImportRow> rowsOfBatch = rows.findByBatchIdOrderByRowNumberAsc(id);
        List<StudentImportRow> fixed = repairRowLinks(rowsOfBatch);
        var actor = access.current();
        int created = 0, updated = 0, skipped = 0;
        Set<String> fileNumbers = new HashSet<>();

        for (StudentImportRow row : fixed) {
            if (row.getStudentNumber() != null) fileNumbers.add(row.getStudentNumber());
            switch (row.getAction()) {
                case NEW -> {
                    createStudent(row, batch.getId());
                    created++;
                }
                case UPDATE -> {
                    updateStudent(row, batch.getId());
                    updated++;
                }
                case SKIP -> {
                    // 跳过的行也要补齐“普通学生”默认权限：历史档案可能没有角色记录。
                    if (row.getMatchedStudentId() != null) {
                        students.findById(row.getMatchedStudentId())
                                .ifPresent(roleService::initializeDefaultPermissions);
                    }
                    skipped++;
                }
                case ERROR -> throw BizException.badRequest("批次中存在校验失败行，不能入库，请重新上传");
            }
        }

        int removed = 0;
        if (batch.getMode() == ImportMode.FULL) {
            for (EvaluationStudent student : students.findAll()) {
                if (!student.isRosterActive() || fileNumbers.contains(student.getStudentNumber())) continue;
                removeFromRoster(student, batch.getId(), null);
                removed++;
            }
        }

        batch.setCreatedRows(created);
        batch.setUpdatedRows(updated);
        batch.setSkippedRows(skipped);
        batch.setRemovedRows(removed);
        batch.setStatus(StudentImportStatus.CONFIRMED);
        batch.setConfirmedAt(Instant.now());
        batch.setConfirmedBy(actor.id());
        if (note != null && !note.isBlank()) batch.setNote(note.strip().length() > 1000
                ? note.strip().substring(0, 1000) : note.strip());
        batches.save(batch);

        LinkedHashMap<String, String> snapshot = AuditSnapshots.studentImport(batch);
        auditLog.record(AuditEntry.of(AuditOperation.STUDENT_IMPORTED)
                .object(AuditObjectType.STUDENT_IMPORT, batch.getId())
                .academicYear(null)
                .after(AuditSnapshots.json(snapshot))
                .reason("管理员确认学生名单导入（" + batch.getMode().getLabel() + "）")
                .remark("文件=" + batch.getOriginalFilename() + "；文件标识=" + batch.getFileSha256()
                        + "；模式=" + batch.getMode().getLabel() + "；重复学号策略=" + batch.getDuplicatePolicy().getLabel()
                        + "；导入行数=" + batch.getTotalRows() + "；新增=" + created + "；更新=" + updated
                        + "；跳过=" + skipped + "；失败=" + batch.getErrorRows() + "；移出名单=" + removed));
        return view(batch, rowsOfBatch, null);
    }

    /* ==================== 查询与取消 ==================== */

    @Transactional(readOnly = true)
    public List<BatchView> list() {
        access.requireAdmin();
        return batches.findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(0, MAX_LIST)).stream()
                .map(batch -> view(batch, List.of()))
                .toList();
    }

    @Transactional(readOnly = true)
    public BatchView detail(Long id) {
        access.requireAdmin();
        StudentImportBatch batch = batch(id);
        List<StudentImportRow> rowsOfBatch = rows.findByBatchIdOrderByRowNumberAsc(id);
        if (rowsOfBatch.size() > MAX_DETAIL_ROWS) rowsOfBatch = rowsOfBatch.subList(0, MAX_DETAIL_ROWS);
        return view(batch, rowsOfBatch, null);
    }

    @Transactional
    public BatchView cancel(Long id, String reason) {
        access.requireAdmin();
        StudentImportBatch batch = batch(id);
        if (batch.getStatus() == StudentImportStatus.CONFIRMED)
            throw BizException.badRequest("已入库的批次不能取消；如需回滚请使用“撤销导入”");
        if (batch.getStatus() == StudentImportStatus.ROLLED_BACK)
            throw BizException.badRequest("已撤销的批次不能取消");
        if (batch.getStatus() == StudentImportStatus.CANCELLED) return view(batch, List.of());
        String why = reason == null || reason.isBlank() ? "管理员取消导入" : reason.strip();
        if (why.length() > 1000) throw BizException.badRequest("取消原因不能超过 1000 字");
        batch.setStatus(StudentImportStatus.CANCELLED);
        batch.setNote(why);
        batches.save(batch);
        auditLog.record(AuditEntry.of(AuditOperation.STUDENT_IMPORT_CANCELLED)
                .object(AuditObjectType.STUDENT_IMPORT, batch.getId())
                .reason(why)
                .remark("文件=" + batch.getOriginalFilename() + "；文件标识=" + batch.getFileSha256()
                        + "；未入库行数=" + batch.getTotalRows()));
        return view(batch, List.of());
    }

    /* ==================== 字典 ==================== */

    @Transactional(readOnly = true)
    public DictionaryView dictionary() {
        access.requireAdmin();
        List<StudentOrgUnit> units = orgUnits.findByEnabledTrueOrderByCollegeAscMajorAscClassNameAsc();
        Map<String, Map<String, List<String>>> grouped = new LinkedHashMap<>();
        for (StudentOrgUnit unit : units) {
            grouped.computeIfAbsent(unit.getCollege(), k -> new LinkedHashMap<>())
                    .computeIfAbsent(unit.getMajor(), k -> new ArrayList<>())
                    .add(unit.getClassName());
        }
        List<CollegeView> colleges = grouped.entrySet().stream()
                .map(college -> new CollegeView(college.getKey(), college.getValue().entrySet().stream()
                        .map(major -> new MajorView(major.getKey(), List.copyOf(major.getValue())))
                        .toList()))
                .toList();
        return new DictionaryView(colleges);
    }

    /** 新增学院-专业-班级字典项；不允许重复项，也不允许导入时自动创建。 */
    @Transactional
    public OrgUnitView addOrgUnit(String college, String major, String className) {
        access.requireAdmin();
        String c = text(college, 128, "学院");
        String m = text(major, 128, "专业");
        String k = text(className, 128, "班级");
        if (orgUnits.existsByCollegeAndMajorAndClassName(c, m, k))
            throw BizException.conflict("该学院-专业-班级已存在：" + c + " / " + m + " / " + k);
        StudentOrgUnit unit = new StudentOrgUnit();
        unit.setCollege(c);
        unit.setMajor(m);
        unit.setClassName(k);
        unit.setEnabled(true);
        unit.setCreatedBy(access.current().account());
        orgUnits.save(unit);
        return new OrgUnitView(c, m, k);
    }

    /* ==================== 内部 ==================== */

    private void createStudent(StudentImportRow row, Long batchId) {
        String number = row.getStudentNumber();
        if (users.findByUsername(number).isPresent())
            throw BizException.conflict("学号 " + number + " 已被其他账号占用，无法创建学生账号");

        User user = new User();
        user.setUsername(number);
        user.setPassword(passwordEncoder.encode(initialPassword()));
        // 初始密码由系统下发：首次登录必须修改后才能进入业务页面（服务端同样拦截）。
        user.setMustChangePassword(true);
        user.setDisplayName(row.getStudentName());
        // 账号权限取自“普通学生”角色定义（全部默认功能），不在这里硬编码权限串。
        user.setAuthorities(roleService.defaultAuthorities());
        user.setEnabled(true);
        user = users.save(user);

        EvaluationStudent student = new EvaluationStudent();
        student.setUserId(user.getId());
        student.setStudentNumber(number);
        student.setClassName(row.getClassName());
        applyProfile(student, row);
        student.setRosterActive(true);
        student.setImportBatchId(batchId);
        student = students.save(student);

        // 回填档案与账号 ID，撤回批次时据此找到本批次新建的对象（不依赖学号二次匹配）。
        row.setMatchedStudentId(student.getId());
        row.setMatchedUserId(user.getId());
        rows.save(row);

        roleService.initializeDefaultPermissions(student);
    }

    private void updateStudent(StudentImportRow row, Long batchId) {
        EvaluationStudent student = students.findByStudentNumber(row.getStudentNumber())
                .orElseThrow(() -> BizException.conflict("学生档案不存在：" + row.getStudentNumber()));
        if (row.getAction() == RowAction.UPDATE && !Objects.equals(student.getClassName(), row.getClassName())) {
            String classError = classChangeError(student, row.getClassName());
            if (classError != null) throw BizException.conflict(classError);
            student.setClassName(row.getClassName());
        }
        applyProfile(student, row);
        student.setRosterActive(true);
        student.setRosterRemovedAt(null);
        student.setImportBatchId(batchId);
        students.save(student);
        row.setMatchedStudentId(student.getId());
        row.setMatchedUserId(student.getUserId());
        rows.save(row);

        users.findById(student.getUserId()).ifPresent(user -> {
            boolean changed = false;
            if (row.getStudentName() != null && !row.getStudentName().isBlank()
                    && !row.getStudentName().equals(user.getDisplayName())) {
                user.setDisplayName(row.getStudentName());
                changed = true;
            }
            if (Boolean.FALSE.equals(user.getEnabled())) {
                user.setEnabled(true);
                changed = true;
            }
            if (changed) users.save(user);
        });
        // 更新已有学生时同样补齐“普通学生”默认权限（不降级已升级的班委/学生会）。
        roleService.initializeDefaultPermissions(student);
    }

    private static void applyProfile(EvaluationStudent student, StudentImportRow row) {
        if (row.getCollege() != null) student.setCollege(row.getCollege());
        if (row.getMajor() != null) student.setMajor(row.getMajor());
        if (row.getGender() != null) student.setGender(row.getGender());
        if (row.getEnrollmentYear() != null && !row.getEnrollmentYear().isBlank()) {
            try {
                student.setEnrollmentYear(Integer.parseInt(row.getEnrollmentYear()));
            } catch (NumberFormatException ignored) {
                // 解析阶段已校验，这里仅防御历史脏数据。
            }
        }
        if (row.getPhone() != null) student.setPhone(row.getPhone());
    }

    private void removeFromRoster(EvaluationStudent student, Long batchId, RollbackTrace trace) {
        if (trace != null) trace.rememberRemoved(student);
        student.setRosterActive(false);
        student.setRosterRemovedAt(Instant.now());
        student.setImportBatchId(batchId);
        students.save(student);
        users.findById(student.getUserId()).ifPresent(user -> {
            user.setEnabled(false);
            users.save(user);
        });
        auditLog.record(AuditEntry.of(AuditOperation.STUDENT_ROSTER_REMOVED)
                .object(AuditObjectType.STUDENT, student.getId())
                .student(student.getId())
                .after(AuditSnapshots.json(AuditSnapshots.student(student)))
                .reason("全量覆盖导入：该生未出现在新名单中，已移出在册")
                .remark("班级=" + student.getClassName() + "；学号=" + student.getStudentNumber()
                        + "；成绩与历史申报数据全部保留，可重新导入恢复"));
    }

    /* ==================== 撤销导入 ==================== */

    /** 撤销预检：撤销会把本批次“新增”的账号删除、“更新”的档案恢复成导入前的值、
     * “移出名单”的学生恢复在册；删除账号后会连带删除该账号在学生库中的档案、角色与成绩匹配。
     * 若有学生已经产生申报/审核数据则拒绝，避免产生孤儿数据。
     * 注意这里不仅要读，还可能回填历史批次缺失的关联（见 repairRowLinks），因此不是只读事务。 */
    @Transactional
    public RollbackImpact rollbackImpact(Long id) {
        access.requireAdmin();
        StudentImportBatch batch = batch(id);
        String blocked = rollbackBlockedReason(batch);
        List<StudentImportRow> rowsOfBatch = rows.findByBatchIdOrderByRowNumberAsc(id);
        int deletes = (int) rowsOfBatch.stream()
                .filter(row -> row.getAction() == RowAction.NEW && row.getMatchedStudentId() != null)
                .count();
        int updates = (int) rowsOfBatch.stream()
                .filter(row -> row.getAction() == RowAction.UPDATE && row.getMatchedStudentId() != null)
                .count();
        int removed = batch.getMode() == ImportMode.FULL ? batch.getRemovedRows() : 0;
        return new RollbackImpact(batch.getId(), batch.getOriginalFilename(), deletes, updates, removed,
                blocked, blocked == null);
    }

    private String rollbackBlockedReason(StudentImportBatch batch) {
        if (batch.getStatus() != StudentImportStatus.CONFIRMED)
            return "只有“已入库”的批次可以撤销，当前状态：" + batch.getStatus().getLabel();
        if (batch.getRolledBackAt() != null) return "该批次已于 " + batch.getRolledBackAt() + " 撤销过，不能重复撤销";
        Set<Long> affected = new HashSet<>();
        for (StudentImportRow row : repairRowLinks(rows.findByBatchIdOrderByRowNumberAsc(batch.getId()))) {
            if (row.getAction() == RowAction.NEW && row.getMatchedStudentId() != null)
                affected.add(row.getMatchedStudentId());
        }
        return rollbackGuard.studentBlockers(affected, this::studentLabel);
    }

    @Transactional
    public RollbackResult rollback(Long id, String reason) {
        access.requireAdmin();
        StudentImportBatch batch = batch(id);
        String blocked = rollbackBlockedReason(batch);
        if (blocked != null) throw BizException.conflict(blocked);
        var actor = access.current();
        RollbackTrace trace = new RollbackTrace();

        for (StudentImportRow row : repairRowLinks(rows.findByBatchIdOrderByRowNumberAsc(id))) {
            switch (row.getAction()) {
                case NEW -> {
                    EvaluationStudent student = row.getMatchedStudentId() == null
                            ? null : students.findById(row.getMatchedStudentId()).orElse(null);
                    if (student != null) deleteCreatedStudent(student, trace);
                }
                case UPDATE -> {
                    EvaluationStudent student = row.getMatchedStudentId() == null
                            ? null : students.findById(row.getMatchedStudentId()).orElse(null);
                    if (student != null) revertUpdatedStudent(student, row, trace);
                }
                default -> { }
            }
        }
        // 全量覆盖被移出的学生：本批次移出的恢复在册
        if (batch.getMode() == ImportMode.FULL) {
            for (EvaluationStudent student : students.findAll()) {
                if (!student.isRosterActive() && Objects.equals(student.getImportBatchId(), batch.getId()))
                    restoreRoster(student, trace);
            }
        }
        // 被本批次“更新”过、但又被后续全量覆盖移出的学生：撤销时同样恢复在册
        for (FormalStudentSnapshot snapshot : trace.profiles) {
            EvaluationStudent student = students.findById(snapshot.id()).orElse(null);
            if (student != null && !student.isRosterActive()) restoreRoster(student, trace);
        }

        batch.setStatus(StudentImportStatus.ROLLED_BACK);
        batch.setRolledBackAt(Instant.now());
        batch.setRolledBackBy(actor.id());
        batch.setRolledBackByName(actor.name());
        batch.setRollbackReason(reason == null ? null : reason.strip().isEmpty() ? null : reason.strip());
        batch.setRolledBackCreatedRows(trace.deletedStudents);
        batch.setRolledBackUpdatedRows(trace.revertedProfiles);
        batch.setRolledBackRemovedRows(trace.restoredRoster);
        batches.save(batch);

        auditLog.record(AuditEntry.of(AuditOperation.STUDENT_IMPORT_ROLLED_BACK)
                .object(AuditObjectType.STUDENT_IMPORT, batch.getId())
                .after(AuditSnapshots.json(AuditSnapshots.studentImport(batch)))
                .reason(reason == null || reason.isBlank() ? "管理员撤销学生导入" : reason.strip())
                .remark("文件=" + batch.getOriginalFilename() + "；删除导入账号=" + trace.deletedStudents
                        + "；恢复档案=" + trace.revertedProfiles + "；恢复在册=" + trace.restoredRoster));
        return new RollbackResult(view(batch, rows.findByBatchIdOrderByRowNumberAsc(id), trace),
                trace.deletedStudents, trace.revertedProfiles, trace.restoredRoster);
    }

    /** 删除本批次新建的学生：先还原档案快照（写审计），再删角色、档案与账号。 */
    private void deleteCreatedStudent(EvaluationStudent student, RollbackTrace trace) {
        Long studentId = student.getId();
        trace.rememberProfile(student);
        trace.rememberRemoved(student);
        StudentRole role = roleService.findByStudentId(studentId);
        if (role != null) roleService.delete(role);
        // 派生数据：成绩匹配按学生档案 ID 关联，删除档案前先清理，避免留下孤立记录。
        students.delete(student);
        trace.deletedStudents++;
        users.findById(student.getUserId()).ifPresent(user -> {
            users.delete(user);
            trace.deletedUsers++;
        });
    }

    /** 恢复被本批次更新的档案字段（只还原导入写过的列，保留导入后人工补充的内容）。 */
    private void revertUpdatedStudent(EvaluationStudent student, StudentImportRow row, RollbackTrace trace) {
        trace.rememberProfile(student);
        student.setClassName(row.getOldClassName() == null ? student.getClassName() : row.getOldClassName());
        student.setCollege(row.getOldCollege());
        student.setMajor(row.getOldMajor());
        student.setGender(row.getOldGender());
        student.setEnrollmentYear(row.getOldEnrollmentYear());
        student.setPhone(row.getOldPhone());
        boolean wasRemoved = !student.isRosterActive();
        if (wasRemoved) {
            student.setRosterActive(true);
            student.setRosterRemovedAt(null);
        }
        students.save(student);
        trace.revertedProfiles++;
        users.findById(student.getUserId()).ifPresent(user -> {
            if (row.getOldStudentName() != null && !row.getOldStudentName().isBlank()
                    && !Objects.equals(user.getDisplayName(), row.getOldStudentName())) {
                user.setDisplayName(row.getOldStudentName());
                users.save(user);
            }
        });
    }

    private void restoreRoster(EvaluationStudent student, RollbackTrace trace) {
        trace.rememberRemoved(student);
        student.setRosterActive(true);
        student.setRosterRemovedAt(null);
        students.save(student);
        users.findById(student.getUserId()).ifPresent(user -> {
            if (Boolean.FALSE.equals(user.getEnabled())) {
                user.setEnabled(true);
                users.save(user);
            }
        });
        trace.restoredRoster++;
    }

    private String studentLabel(Long studentId) {
        return students.findById(studentId)
                .map(item -> {
                    String name = users.findById(item.getUserId()).map(User::getDisplayName).orElse(null);
                    return item.getStudentNumber() + (name == null ? "" : " " + name);
                })
                .orElse(null);
    }

    /**
     * 修复历史批次的逐行关联：早期版本入库时没有把新建档案的 ID 回填到明细行，
     * 导致撤销找不到“本批次新建的账号”。这里按学号补一次，并立即持久化。
     */
    private List<StudentImportRow> repairRowLinks(List<StudentImportRow> rowsOfBatch) {
        boolean changed = false;
        for (StudentImportRow row : rowsOfBatch) {
            if (row.getAction() != RowAction.NEW || row.getMatchedStudentId() != null) continue;
            EvaluationStudent student = row.getStudentNumber() == null ? null
                    : students.findByStudentNumber(row.getStudentNumber()).orElse(null);
            // 只认“由本批次创建”的档案：来源批次一致，或早期数据来源为空但档案确实存在。
            if (student == null) continue;
            if (student.getImportBatchId() != null && !student.getImportBatchId().equals(row.getBatchId()))
                continue;
            row.setMatchedStudentId(student.getId());
            row.setMatchedUserId(student.getUserId());
            rows.save(row);
            changed = true;
        }
        return rowsOfBatch;
    }

    /** 记录命中学号学生导入前的档案值，撤销导入时据此还原。 */
    private void snapshotProfile(StudentImportRow row, EvaluationStudent student) {        String name = users.findById(student.getUserId()).map(User::getDisplayName).orElse(null);
        row.setOldStudentName(name);
        row.setOldCollege(student.getCollege());
        row.setOldMajor(student.getMajor());
        row.setOldGender(student.getGender());
        row.setOldEnrollmentYear(student.getEnrollmentYear());
        row.setOldPhone(student.getPhone());
        row.setOldClassName(student.getClassName());
    }

    /** 撤销过程中收集的回滚统计与变更前快照（用于审计与界面提示）。 */
    public static final class RollbackTrace {
        int deletedStudents;
        int deletedUsers;
        int revertedProfiles;
        int restoredRoster;
        final List<FormalStudentSnapshot> profiles = new ArrayList<>();
        final List<FormalStudentSnapshot> removed = new ArrayList<>();

        void rememberProfile(EvaluationStudent student) {
            if (profiles.stream().noneMatch(item -> item.id().equals(student.getId())))
                profiles.add(new FormalStudentSnapshot(student));
        }

        void rememberRemoved(EvaluationStudent student) {
            if (removed.stream().noneMatch(item -> item.id().equals(student.getId())))
                removed.add(new FormalStudentSnapshot(student));
        }
    }

    /** 撤销前学生档案的关键字段快照，写入审计日志便于追溯。 */
    public record FormalStudentSnapshot(Long id, String studentNumber, String className, String college,
                                        String major, boolean rosterActive) {
        public FormalStudentSnapshot(EvaluationStudent student) {
            this(student.getId(), student.getStudentNumber(), student.getClassName(), student.getCollege(),
                    student.getMajor(), student.isRosterActive());
        }
    }

    /**
     * 已有申报的学生不能通过导入更换班级：申报记录绑定原班级的申报周期，
     * 换班会导致历史数据与周期口径不一致，需先在档案中单独处理。
     */
    private String classChangeError(EvaluationStudent student, String newClassName) {
        if (newClassName == null || Objects.equals(student.getClassName(), newClassName)) return null;
        if (submissions.countActiveByStudentId(student.getId()) > 0)
            return "该生已有 " + submissions.countActiveByStudentId(student.getId())
                    + " 条申报记录，不能通过导入更换班级（" + student.getClassName() + " → " + newClassName + "）";
        return null;
    }

    private List<EvaluationStudent> removals(List<StudentImportRow> parsed, Map<String, EvaluationStudent> existing) {
        Set<String> numbers = new HashSet<>();
        for (StudentImportRow row : parsed) if (row.getStudentNumber() != null) numbers.add(row.getStudentNumber());
        return existing.values().stream()
                .filter(EvaluationStudent::isRosterActive)
                .filter(student -> !numbers.contains(student.getStudentNumber()))
                .sorted(Comparator.comparing(EvaluationStudent::getStudentNumber))
                .toList();
    }

    private Dictionary loadDictionary() {
        Set<String> colleges = new HashSet<>();
        Set<String> majors = new HashSet<>();
        Set<String> classes = new HashSet<>();
        for (StudentOrgUnit unit : orgUnits.findByEnabledTrueOrderByCollegeAscMajorAscClassNameAsc()) {
            colleges.add(unit.getCollege());
            majors.add(key(unit.getCollege(), unit.getMajor()));
            classes.add(key(unit.getCollege(), unit.getMajor(), unit.getClassName()));
        }
        return new Dictionary(colleges, majors, classes);
    }

    private record Dictionary(Set<String> colleges, Set<String> majors, Set<String> classes) {}

    private static String key(String... parts) {
        return String.join("\u0000", parts);
    }

    private StudentRosterParser.ParsedSheet parse(byte[] content) {
        try (InputStream input = new ByteArrayInputStream(content)) {
            return parser.parse(input);
        } catch (BizException ex) {
            throw ex;
        } catch (IOException ex) {
            throw BizException.badRequest("读取 Excel 文件失败：" + ex.getMessage());
        }
    }

    private static byte[] readFile(MultipartFile file) {
        if (file == null || file.isEmpty()) throw BizException.badRequest("请选择要导入的 Excel 名单文件");
        if (file.getSize() > MAX_FILE_BYTES) throw BizException.badRequest("导入文件不能超过 10MB");
        String filename = safeFilename(file.getOriginalFilename());
        if (!filename.toLowerCase(Locale.ROOT).endsWith(".xlsx"))
            throw BizException.badRequest("仅支持 .xlsx 文件，请使用系统提供的标准模板");
        try {
            return file.getBytes();
        } catch (IOException ex) {
            throw BizException.badRequest("读取上传文件失败：" + ex.getMessage());
        }
    }

    private static String errorSummary(List<StudentImportRow> rows) {
        StringBuilder builder = new StringBuilder();
        int count = 0;
        long total = rows.stream().filter(row -> row.getAction() == RowAction.ERROR).count();
        for (StudentImportRow row : rows) {
            if (row.getAction() != RowAction.ERROR) continue;
            if (count >= 20) break;
            String line = "第" + row.getRowNumber() + "行 " + (row.getStudentNumber() == null ? "" : row.getStudentNumber())
                    + "：" + row.getError();
            if (builder.length() + line.length() + 1 > MAX_ERROR_SUMMARY) break;
            if (builder.length() > 0) builder.append('\n');
            builder.append(line);
            count++;
        }
        if (total > count) {
            if (builder.length() > 0) builder.append('\n');
            builder.append("……共 ").append(total).append(" 条错误，仅显示前 ").append(count).append(" 条");
        }
        return builder.isEmpty() ? null : builder.toString();
    }

    private BatchView view(StudentImportBatch batch, List<StudentImportRow> rowsOfBatch) {
        return view(batch, rowsOfBatch, null);
    }

    /** trace 为撤销时的回滚统计快照，普通查看传 null。 */
    private BatchView view(StudentImportBatch batch, List<StudentImportRow> rowsOfBatch, RollbackTrace trace) {
        List<RowView> rowViews = rowsOfBatch.stream().map(StudentRosterService::rowView).toList();
        boolean canRollback = batch.getStatus() == StudentImportStatus.CONFIRMED
                && batch.getRolledBackAt() == null;
        return new BatchView(batch.getId(), batch.getOriginalFilename(), batch.getFileSha256(), batch.getFileSize(),
                batch.getMode().name(), batch.getMode().getLabel(),
                batch.getDuplicatePolicy().name(), batch.getDuplicatePolicy().getLabel(),
                batch.getStatus().name(), batch.getStatus().getLabel(), batch.getTotalRows(), batch.getNewRows(),
                batch.getUpdateRows(), batch.getSkipRows(), batch.getErrorRows(), batch.getRemoveRows(),
                batch.getCreatedRows(), batch.getUpdatedRows(), batch.getSkippedRows(), batch.getRemovedRows(),
                batch.getErrorSummary(), batch.getNote(), batch.getUploadedBy(), batch.getUploadedByName(),
                batch.getCreatedAt(), batch.getConfirmedAt(),
                batch.getRolledBackAt(), batch.getRolledBackByName(), batch.getRollbackReason(),
                canRollback, rowViews);
    }

    private static RowView rowView(StudentImportRow row) {
        return new RowView(row.getRowNumber(), row.getStudentNumber(), row.getStudentName(), row.getGender(),
                row.getCollege(), row.getMajor(), row.getClassName(), row.getEnrollmentYear(), row.getPhone(),
                row.getAction().name(), row.getAction().getLabel(), row.getError(), row.getMatchedStudentId());
    }

    private StudentImportBatch batch(Long id) {
        if (id == null) throw BizException.badRequest("导入批次ID不能为空");
        return batches.findById(id).orElseThrow(() -> BizException.notFound("学生导入批次"));
    }

    private String displayName(EvaluationStudent student) {
        return users.findById(student.getUserId()).map(User::getDisplayName).orElse(null);
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    private static String text(String value, int max, String name) {
        if (value == null || value.isBlank()) throw BizException.badRequest(name + "不能为空");
        String trimmed = value.trim();
        if (trimmed.length() > max) throw BizException.badRequest(name + "超出长度限制");
        return trimmed;
    }

    /** 初始密码：默认 123456，可通过 evaluation.roster.default-password 覆盖；纯空白视为未配置。 */
    private String initialPassword() {
        return defaultPassword == null || defaultPassword.isBlank() ? "123456" : defaultPassword.trim();
    }

    private static String safeFilename(String original) {
        String name = original == null ? "" : original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).trim();
        if (name.isEmpty()) return "students.xlsx";
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }
}
