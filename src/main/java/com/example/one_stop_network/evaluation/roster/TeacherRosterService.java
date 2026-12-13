package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.*;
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

/**
 * 教师名单批量导入（师生档案的教师部分）。
 *
 * <p>与学生名单导入同一套流程：上传 → 逐行校验（固定表头、必填、工号格式、工号冲突）
 * → 返回预览与错误明细（不写库）→ 管理员确认后写入（全量覆盖需二次确认）。
 * 导入同时创建教师登录账号（账号=工号，角色为普通老师）。</p>
 */
@Service
public class TeacherRosterService {

    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
    private static final int MAX_DETAIL_ROWS = 2000;
    private static final int MAX_ERROR_SUMMARY = 4000;

    public record RowView(int rowNumber, String employeeNo, String name, String gender, String college,
                          String title, String position, String phone, String email,
                          String action, String actionLabel, String error, Long matchedTeacherId) {}

    public record BatchView(Long id, String originalFilename, String fileSha256, long fileSize, String mode,
                            String modeLabel, String duplicatePolicy, String duplicatePolicyLabel,
                            String status, String statusLabel, int totalRows, int newRows, int updateRows,
                            int skipRows, int errorRows, int removeRows, int createdRows, int updatedRows,
                            int skippedRows, int removedRows, String errorSummary, String note,
                            Long uploadedBy, String uploadedByName, Instant createdAt, Instant confirmedAt,
                            Instant rolledBackAt, String rolledBackByName, String rollbackReason,
                            boolean canRollback, List<RowView> rows) {}

    /** 撤销预检：本次撤销会删除多少教师账号、恢复多少档案、恢复多少在册。 */
    public record RollbackImpact(Long batchId, String filename, int deleteAccounts, int revertProfiles,
                                 int restoreRoster, String blockedReason, boolean canRollback) {}

    public record RollbackResult(BatchView batch, int deletedAccounts, int revertedProfiles, int restoredRoster) {}

    public record RemovalView(Long teacherId, String employeeNo, String name, String college) {}

    public record PreviewView(BatchView batch, List<RemovalView> removals) {}

    private final TeacherImportBatchRepository batches;
    private final TeacherImportRowRepository rows;
    private final TeacherProfileRepository teachers;
    private final UserRepository users;
    private final TeacherClassBindingRepository classBindings;
    private final StudentImportFileStore fileStore;
    private final EvaluationAccess access;
    private final EvaluationAuditService auditLog;
    private final PasswordEncoder passwordEncoder;

    @Value("${evaluation.roster.default-password:123456}")
    private String defaultPassword = "123456";

    private final TeacherRosterParser parser = new TeacherRosterParser();

    public TeacherRosterService(TeacherImportBatchRepository batches, TeacherImportRowRepository rows,
                                TeacherProfileRepository teachers, UserRepository users,
                                TeacherClassBindingRepository classBindings,
                                StudentImportFileStore fileStore, EvaluationAccess access,
                                EvaluationAuditService auditLog, PasswordEncoder passwordEncoder) {
        this.batches = batches; this.rows = rows; this.teachers = teachers; this.users = users;
        this.classBindings = classBindings;
        this.fileStore = fileStore; this.access = access; this.auditLog = auditLog;
        this.passwordEncoder = passwordEncoder;
    }

    public static byte[] template() {
        return TeacherTemplateWriter.template();
    }

    @Transactional
    public PreviewView preview(MultipartFile file, String modeValue, String policyValue) {
        access.requireAdmin();
        ImportMode mode = ImportMode.parse(modeValue);
        DuplicatePolicy policy = DuplicatePolicy.parse(policyValue);
        byte[] content = readFile(file);
        String filename = safeFilename(file.getOriginalFilename());
        String sha = fileStore.sha256(content);
        TeacherRosterParser.ParsedSheet sheet = parse(content);

        Map<String, TeacherProfile> existing = new HashMap<>();
        for (TeacherProfile teacher : teachers.findAll()) existing.put(teacher.getEmployeeNo(), teacher);

        List<TeacherImportRow> saved = new ArrayList<>();
        int newRows = 0, updateRows = 0, skipRows = 0, errorRows = 0;
        for (TeacherRosterParser.ParsedRow parsed : sheet.rows()) {
            List<String> errors = new ArrayList<>();
            if (parsed.hasError()) errors.add(parsed.error());

            TeacherProfile matched = parsed.employeeNo().isEmpty() ? null : existing.get(parsed.employeeNo());
            RowAction action;
            if (!errors.isEmpty()) {
                action = RowAction.ERROR;
            } else if (matched == null) {
                if (users.findByUsername(parsed.employeeNo()).isPresent()) {
                    errors.add("工号已被其他账号占用（用户：" + parsed.employeeNo() + "），请先在用户管理中处理");
                    action = RowAction.ERROR;
                } else {
                    action = RowAction.NEW;
                }
            } else if (!matched.isRosterActive() || policy == DuplicatePolicy.UPDATE) {
                action = RowAction.UPDATE;
            } else {
                action = RowAction.SKIP;
            }

            switch (action) {
                case NEW -> newRows++;
                case UPDATE -> updateRows++;
                case SKIP -> skipRows++;
                case ERROR -> errorRows++;
            }

            TeacherImportRow row = new TeacherImportRow();
            row.setRowNumber(parsed.rowNumber());
            row.setEmployeeNo(emptyToNull(parsed.employeeNo()));
            row.setName(emptyToNull(parsed.name()));
            row.setGender(emptyToNull(parsed.gender()));
            row.setCollege(emptyToNull(parsed.college()));
            row.setTitle(emptyToNull(parsed.title()));
            row.setPosition(emptyToNull(parsed.position()));
            row.setPhone(emptyToNull(parsed.phone()));
            row.setEmail(emptyToNull(parsed.email()));
            row.setAction(action);
            row.setError(errors.isEmpty() ? null : String.join("；", errors));
            row.setMatchedTeacherId(matched == null ? null : matched.getId());
            row.setMatchedUserId(matched == null ? null : matched.getUserId());
            if (matched != null) {
                row.setOldName(matched.getName());
                row.setOldGender(matched.getGender());
                row.setOldCollege(matched.getCollege());
                row.setOldTitle(matched.getTitle());
                row.setOldPosition(matched.getPosition());
                row.setOldPhone(matched.getPhone());
                row.setOldEmail(matched.getEmail());
            }
            saved.add(row);
        }

        List<TeacherProfile> removals = mode == ImportMode.FULL ? removals(saved, existing) : List.of();
        var actor = access.current();
        TeacherImportBatch batch = new TeacherImportBatch();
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
        for (TeacherImportRow row : saved) row.setBatchId(batch.getId());
        rows.saveAll(saved);

        return new PreviewView(view(batch, saved, null),
                removals.stream().map(item -> new RemovalView(item.getId(), item.getEmployeeNo(),
                        item.getName(), item.getCollege())).toList());
    }

    @Transactional
    public BatchView confirm(Long id, boolean confirmFullOverwrite, String note) {
        access.requireAdmin();
        TeacherImportBatch batch = batch(id);
        if (batch.getStatus() == StudentImportStatus.CANCELLED)
            throw BizException.badRequest("该导入批次已取消，不能确认；请重新上传名单");
        if (batch.getStatus() == StudentImportStatus.CONFIRMED)
            return view(batch, rows.findByBatchIdOrderByRowNumberAsc(batch.getId()), null);
        if (batch.getErrorRows() > 0)
            throw BizException.badRequest("本次导入有 " + batch.getErrorRows()
                    + " 行未通过校验，失败行不会入库；请修正错误后重新上传，全部通过后才能提交");
        if (batch.getMode() == ImportMode.FULL && !confirmFullOverwrite)
            throw BizException.badRequest("全量覆盖会移出名单外的教师，需要二次确认后才能提交");

        List<TeacherImportRow> rowsOfBatch = rows.findByBatchIdOrderByRowNumberAsc(id);
        var actor = access.current();
        int created = 0, updated = 0, skipped = 0;
        Set<String> fileNumbers = new HashSet<>();
        for (TeacherImportRow row : rowsOfBatch) {
            if (row.getEmployeeNo() != null) fileNumbers.add(row.getEmployeeNo());
            switch (row.getAction()) {
                case NEW -> { createTeacher(row, batch.getId()); created++; }
                case UPDATE -> { updateTeacher(row, batch.getId()); updated++; }
                case SKIP -> skipped++;
                case ERROR -> throw BizException.badRequest("批次中存在校验失败行，不能入库，请重新上传");
            }
        }

        int removed = 0;
        if (batch.getMode() == ImportMode.FULL) {
            for (TeacherProfile teacher : teachers.findAll()) {
                if (!teacher.isRosterActive() || fileNumbers.contains(teacher.getEmployeeNo())) continue;
                teacher.setRosterActive(false);
                teacher.setRosterRemovedAt(Instant.now());
                teacher.setImportBatchId(batch.getId());
                teachers.save(teacher);
                users.findById(teacher.getUserId()).ifPresent(user -> {
                    user.setEnabled(false);
                    users.save(user);
                });
                auditLog.record(AuditEntry.of(AuditOperation.TEACHER_ROSTER_REMOVED)
                        .object(AuditObjectType.TEACHER, teacher.getId())
                        .after(AuditSnapshots.json(TeacherProfileService.snapshot(teacher)))
                        .reason("全量覆盖导入：该教师未出现在新名单中，已移出在册")
                        .remark("工号=" + teacher.getEmployeeNo() + "；档案与历史数据保留，可重新导入恢复"));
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
        if (note != null && !note.isBlank())
            batch.setNote(note.strip().length() > 1000 ? note.strip().substring(0, 1000) : note.strip());
        batches.save(batch);

        auditLog.record(AuditEntry.of(AuditOperation.TEACHER_IMPORTED)
                .object(AuditObjectType.TEACHER_IMPORT, batch.getId())
                .after(AuditSnapshots.json(snapshot(batch)))
                .reason("管理员确认教师名单导入（" + batch.getMode().getLabel() + "）")
                .remark("文件=" + batch.getOriginalFilename() + "；文件标识=" + batch.getFileSha256()
                        + "；模式=" + batch.getMode().getLabel() + "；重复工号策略=" + batch.getDuplicatePolicy().getLabel()
                        + "；导入行数=" + batch.getTotalRows() + "；新增=" + created + "；更新=" + updated
                        + "；跳过=" + skipped + "；失败=" + batch.getErrorRows() + "；移出名单=" + removed));
        return view(batch, rowsOfBatch, null);
    }

    @Transactional(readOnly = true)
    public List<BatchView> list() {
        access.requireAdmin();
        return batches.findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(0, 100)).stream()
                .map(batch -> view(batch, List.of(), null))
                .toList();
    }

    @Transactional(readOnly = true)
    public BatchView detail(Long id) {
        access.requireAdmin();
        TeacherImportBatch batch = batch(id);
        List<TeacherImportRow> rowsOfBatch = rows.findByBatchIdOrderByRowNumberAsc(id);
        if (rowsOfBatch.size() > MAX_DETAIL_ROWS) rowsOfBatch = rowsOfBatch.subList(0, MAX_DETAIL_ROWS);
        return view(batch, rowsOfBatch, null);
    }

    /* ---------------- 内部 ---------------- */

    private void createTeacher(TeacherImportRow row, Long batchId) {
        String no = row.getEmployeeNo();
        if (users.findByUsername(no).isPresent())
            throw BizException.conflict("工号 " + no + " 已被其他账号占用，无法创建教师账号");
        User user = new User();
        user.setUsername(no);
        user.setPassword(passwordEncoder.encode(initialPassword()));
        // 初始密码由系统下发：首次登录必须修改后才能进入业务页面（服务端同样拦截）。
        user.setMustChangePassword(true);
        user.setDisplayName(row.getName());
        // 教师模板没有独立角色列：职务含“辅导员”即授予辅导员权限，其余为普通老师。
        // 已有账号的角色不会被重复导入改动，需要升降级请在教师档案里用角色下拉调整。
        user.setAuthorities(TeacherRole.authoritiesCsv(TeacherRole.fromPosition(row.getPosition())));
        user.setEnabled(true);
        user = users.save(user);

        TeacherProfile teacher = new TeacherProfile();
        teacher.setUserId(user.getId());
        teacher.setEmployeeNo(no);
        teacher.setName(row.getName());
        teacher.setGender(row.getGender());
        teacher.setCollege(row.getCollege());
        teacher.setTitle(row.getTitle());
        teacher.setPosition(row.getPosition());
        teacher.setPhone(row.getPhone());
        teacher.setEmail(row.getEmail());
        teacher.setRosterActive(true);
        teacher.setImportBatchId(batchId);
        teachers.save(teacher);
        // 回填教师与账号 ID，撤销批次时据此找到本批次新建的对象。
        row.setMatchedTeacherId(teacher.getId());
        row.setMatchedUserId(user.getId());
        rows.save(row);
    }

    private void updateTeacher(TeacherImportRow row, Long batchId) {
        TeacherProfile teacher = teachers.findByEmployeeNo(row.getEmployeeNo())
                .orElseThrow(() -> BizException.conflict("教师档案不存在：" + row.getEmployeeNo()));
        teacher.setName(row.getName());
        teacher.setGender(row.getGender());
        teacher.setCollege(row.getCollege());
        teacher.setTitle(row.getTitle());
        teacher.setPosition(row.getPosition());
        teacher.setPhone(row.getPhone());
        teacher.setEmail(row.getEmail());
        teacher.setRosterActive(true);
        teacher.setRosterRemovedAt(null);
        teacher.setImportBatchId(batchId);
        teachers.save(teacher);
        row.setMatchedTeacherId(teacher.getId());
        row.setMatchedUserId(teacher.getUserId());
        rows.save(row);
        users.findById(teacher.getUserId()).ifPresent(user -> {
            boolean changed = false;
            if (row.getName() != null && !Objects.equals(user.getDisplayName(), row.getName())) {
                user.setDisplayName(row.getName());
                changed = true;
            }
            if (Boolean.FALSE.equals(user.getEnabled())) {
                user.setEnabled(true);
                changed = true;
            }
            if (changed) users.save(user);
        });
    }

    private List<TeacherProfile> removals(List<TeacherImportRow> parsed, Map<String, TeacherProfile> existing) {
        Set<String> numbers = new HashSet<>();
        for (TeacherImportRow row : parsed) if (row.getEmployeeNo() != null) numbers.add(row.getEmployeeNo());
        return existing.values().stream()
                .filter(TeacherProfile::isRosterActive)
                .filter(teacher -> !numbers.contains(teacher.getEmployeeNo()))
                .sorted(Comparator.comparing(TeacherProfile::getEmployeeNo))
                .toList();
    }

    private TeacherRosterParser.ParsedSheet parse(byte[] content) {
        try (InputStream input = new ByteArrayInputStream(content)) {
            return parser.parse(input);
        } catch (BizException ex) {
            throw ex;
        } catch (IOException ex) {
            throw BizException.badRequest("读取 Excel 文件失败：" + ex.getMessage());
        }
    }

    private static byte[] readFile(MultipartFile file) {
        if (file == null || file.isEmpty()) throw BizException.badRequest("请选择要导入的教师名单文件");
        if (file.getSize() > MAX_FILE_BYTES) throw BizException.badRequest("导入文件不能超过 10MB");
        String filename = safeFilename(file.getOriginalFilename());
        if (!filename.toLowerCase(Locale.ROOT).endsWith(".xlsx"))
            throw BizException.badRequest("仅支持 .xlsx 文件，请使用系统提供的教师标准模板");
        try {
            return file.getBytes();
        } catch (IOException ex) {
            throw BizException.badRequest("读取上传文件失败：" + ex.getMessage());
        }
    }

    private static String errorSummary(List<TeacherImportRow> rows) {
        StringBuilder builder = new StringBuilder();
        int count = 0;
        long total = rows.stream().filter(row -> row.getAction() == RowAction.ERROR).count();
        for (TeacherImportRow row : rows) {
            if (row.getAction() != RowAction.ERROR) continue;
            if (count >= 20) break;
            String line = "第" + row.getRowNumber() + "行 " + (row.getEmployeeNo() == null ? "" : row.getEmployeeNo())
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

    private BatchView view(TeacherImportBatch batch, List<TeacherImportRow> rowsOfBatch, RollbackTrace trace) {
        List<RowView> rowViews = rowsOfBatch.stream().map(TeacherRosterService::rowView).toList();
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

    /* ==================== 撤销导入 ==================== */

    /** 撤销预检：撤销会删除本批次新建的教师账号、还原被覆盖的档案、恢复被移出名单的教师。 */
    @Transactional(readOnly = true)
    public RollbackImpact rollbackImpact(Long id) {
        access.requireAdmin();
        TeacherImportBatch batch = batch(id);
        String blocked = rollbackBlockedReason(batch);
        List<TeacherImportRow> rowsOfBatch = rows.findByBatchIdOrderByRowNumberAsc(id);
        int deletes = (int) rowsOfBatch.stream()
                .filter(row -> row.getAction() == RowAction.NEW && row.getMatchedTeacherId() != null).count();
        int updates = (int) rowsOfBatch.stream()
                .filter(row -> row.getAction() == RowAction.UPDATE && row.getMatchedTeacherId() != null).count();
        int restored = batch.getMode() == ImportMode.FULL ? batch.getRemovedRows() : 0;
        return new RollbackImpact(batch.getId(), batch.getOriginalFilename(), deletes, updates, restored, blocked,
                blocked == null);
    }

    private String rollbackBlockedReason(TeacherImportBatch batch) {
        if (batch.getStatus() != StudentImportStatus.CONFIRMED)
            return "只有“已入库”的批次可以撤销，当前状态：" + batch.getStatus().getLabel();
        if (batch.getRolledBackAt() != null)
            return "该批次已于 " + batch.getRolledBackAt() + " 撤销过，不能重复撤销";
        return null;
    }

    @Transactional
    public RollbackResult rollback(Long id, String reason) {
        access.requireAdmin();
        TeacherImportBatch batch = batch(id);
        String blocked = rollbackBlockedReason(batch);
        if (blocked != null) throw BizException.conflict(blocked);
        var actor = access.current();
        int deleted = 0, reverted = 0, restored = 0;
        Set<Long> touched = new HashSet<>();

        for (TeacherImportRow row : rows.findByBatchIdOrderByRowNumberAsc(id)) {
            TeacherProfile teacher = row.getMatchedTeacherId() == null ? null
                    : teachers.findById(row.getMatchedTeacherId()).orElse(null);
            if (teacher == null) continue;
            touched.add(teacher.getId());
            if (row.getAction() == RowAction.NEW) {
                teachers.delete(teacher);
                users.findById(teacher.getUserId()).ifPresent(user -> {
                    classBindings.deleteByUserId(user.getId());
                    users.delete(user);
                });
                deleted++;
            } else if (row.getAction() == RowAction.UPDATE) {
                teacher.setName(row.getOldName());
                teacher.setGender(row.getOldGender());
                teacher.setCollege(row.getOldCollege());
                teacher.setTitle(row.getOldTitle());
                teacher.setPosition(row.getOldPosition());
                teacher.setPhone(row.getOldPhone());
                teacher.setEmail(row.getOldEmail());
                if (!teacher.isRosterActive()) {
                    teacher.setRosterActive(true);
                    teacher.setRosterRemovedAt(null);
                }
                teachers.save(teacher);
                users.findById(teacher.getUserId()).ifPresent(user -> {
                    if (row.getOldName() != null && !Objects.equals(user.getDisplayName(), row.getOldName())) {
                        user.setDisplayName(row.getOldName());
                        users.save(user);
                    }
                });
                reverted++;
            }
        }
        if (batch.getMode() == ImportMode.FULL) {
            for (TeacherProfile teacher : teachers.findAll()) {
                if (!teacher.isRosterActive() && Objects.equals(teacher.getImportBatchId(), batch.getId())) {
                    teacher.setRosterActive(true);
                    teacher.setRosterRemovedAt(null);
                    teachers.save(teacher);
                    users.findById(teacher.getUserId()).ifPresent(user -> {
                        if (Boolean.FALSE.equals(user.getEnabled())) {
                            user.setEnabled(true);
                            users.save(user);
                        }
                    });
                    restored++;
                }
            }
        }

        batch.setStatus(StudentImportStatus.ROLLED_BACK);
        batch.setRolledBackAt(Instant.now());
        batch.setRolledBackBy(actor.id());
        batch.setRolledBackByName(actor.name());
        batch.setRollbackReason(reason == null || reason.isBlank() ? null : reason.strip());
        batch.setRolledBackCreatedRows(deleted);
        batch.setRolledBackUpdatedRows(reverted);
        batch.setRolledBackRemovedRows(restored);
        batches.save(batch);

        auditLog.record(AuditEntry.of(AuditOperation.TEACHER_IMPORT_ROLLED_BACK)
                .object(AuditObjectType.TEACHER_IMPORT, batch.getId())
                .after(AuditSnapshots.json(snapshot(batch)))
                .reason(reason == null || reason.isBlank() ? "管理员撤销教师导入" : reason.strip())
                .remark("文件=" + batch.getOriginalFilename() + "；删除导入账号=" + deleted
                        + "；恢复档案=" + reverted + "；恢复在册=" + restored));
        return new RollbackResult(view(batch, rows.findByBatchIdOrderByRowNumberAsc(id), null),
                deleted, reverted, restored);
    }

    /** 兼容重载：普通查看不收集回滚统计。 */
    private BatchView view(TeacherImportBatch batch, List<TeacherImportRow> rowsOfBatch) {
        return view(batch, rowsOfBatch, null);
    }

    /** 撤销统计占位：教师侧无额外快照，保留参数以便与学生导入接口保持一致。 */
    private record RollbackTrace() {}

    private static RowView rowView(TeacherImportRow row) {
        return new RowView(row.getRowNumber(), row.getEmployeeNo(), row.getName(), row.getGender(), row.getCollege(),
                row.getTitle(), row.getPosition(), row.getPhone(), row.getEmail(),
                row.getAction().name(), row.getAction().getLabel(), row.getError(), row.getMatchedTeacherId());
    }

    private static LinkedHashMap<String, String> snapshot(TeacherImportBatch b) {
        if (b == null) return AuditSnapshots.of();
        return AuditSnapshots.of(
                "id", b.getId(),
                "originalFilename", b.getOriginalFilename(),
                "fileSha256", b.getFileSha256(),
                "mode", b.getMode(),
                "duplicatePolicy", b.getDuplicatePolicy(),
                "status", b.getStatus(),
                "totalRows", b.getTotalRows(),
                "newRows", b.getNewRows(),
                "updateRows", b.getUpdateRows(),
                "skipRows", b.getSkipRows(),
                "errorRows", b.getErrorRows(),
                "removeRows", b.getRemoveRows(),
                "createdRows", b.getCreatedRows(),
                "updatedRows", b.getUpdatedRows(),
                "removedRows", b.getRemovedRows());
    }

    private TeacherImportBatch batch(Long id) {
        if (id == null) throw BizException.badRequest("导入批次ID不能为空");
        return batches.findById(id).orElseThrow(() -> BizException.notFound("教师导入批次"));
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    /** 初始密码：默认 123456，可通过 evaluation.roster.default-password 覆盖；纯空白视为未配置。 */
    private String initialPassword() {
        return defaultPassword == null || defaultPassword.isBlank() ? "123456" : defaultPassword.trim();
    }

    private static String safeFilename(String original) {
        String name = original == null ? "" : original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).trim();
        if (name.isEmpty()) return "teachers.xlsx";
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }
}
