package com.example.one_stop_network.evaluation.grade.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.*;
import com.example.one_stop_network.evaluation.domain.EvaluationAudit;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.grade.api.ManualGradeRequest;
import com.example.one_stop_network.evaluation.grade.domain.EvaluationCourseGrade;
import com.example.one_stop_network.evaluation.grade.domain.EvaluationGradeImport;
import com.example.one_stop_network.evaluation.grade.domain.EvaluationStudentGrade;
import com.example.one_stop_network.evaluation.grade.domain.GradeImportStatus;
import com.example.one_stop_network.evaluation.grade.repository.EvaluationCourseGradeRepository;
import com.example.one_stop_network.evaluation.grade.repository.EvaluationGradeImportRepository;
import com.example.one_stop_network.evaluation.grade.repository.EvaluationStudentGradeRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationAuditRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 成绩导入与绩点计算服务。
 *
 * <p>定位在“创建申报周期之前”：辅导员先导入班级成绩 Excel，系统按学分加权
 * 计算加权平均分、平均绩点与政策智育折算分；解析结果先进入 PARSED，
 * 管理员确认后才作为该学年班级的基础数据。确认动作本身不自动创建周期，
 * 由前端引导进入“申报周期”页继续。</p>
 */
@Service
public class GradeImportService {
    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
    private static final String DEFAULT_TERM = "全学年";
    private static final int MAX_ERROR_SUMMARY = 4000;
    /** 手动录入的行数上限，与 .xlsx 读取器保持一致。 */
    private static final int MAX_MANUAL_ROWS = 5000;
    /** 手动录入的固定表头：与下载模板的列顺序一致。 */
    private static final List<String> MANUAL_HEADERS =
            List.of("学号", "姓名", "课程代码", "课程", "学分", "成绩", "备注");

    public record ImportView(Long id, String academicYear, String className, String term, String originalFilename,
                             GradeImportStatus status, int totalRows, int validRows, int errorRows,
                             int unknownStudents, String errorSummary, Long uploadedBy,
                             Instant createdAt, Instant confirmedAt) {
        static ImportView from(EvaluationGradeImport item) {
            return new ImportView(item.getId(), item.getAcademicYear(), item.getClassName(), item.getTerm(),
                    item.getOriginalFilename(), item.getStatus(), item.getTotalRows(), item.getValidRows(),
                    item.getErrorRows(), item.getUnknownStudents(), item.getErrorSummary(), item.getUploadedBy(),
                    item.getCreatedAt(), item.getConfirmedAt());
        }
    }

    public record StudentGradeView(Long matchedStudentId, String studentNumber, String studentName,
                                   int courseCount, BigDecimal totalCredits, BigDecimal weightedAverage,
                                   BigDecimal weightedGpa, BigDecimal academicScore) {
        static StudentGradeView from(EvaluationStudentGrade item) {
            return new StudentGradeView(item.getMatchedStudentId(), item.getStudentNumber(), item.getStudentName(),
                    item.getCourseCount(), item.getTotalCredits(), item.getWeightedAverage(),
                    item.getWeightedGpa(), item.getAcademicScore());
        }
    }

    public record CourseGradeView(int rowNumber, String studentNumber, String studentName, String courseCode,
                                  String courseName, BigDecimal credit, String rawScore, BigDecimal score,
                                  String note, boolean included, String error) {
        static CourseGradeView from(EvaluationCourseGrade item) {
            return new CourseGradeView(item.getRowNumber(), item.getStudentNumber(), item.getStudentName(),
                    item.getCourseCode(), item.getCourseName(), item.getCredit(), item.getRawScore(),
                    item.getScore(), item.getNote(), item.isIncluded(), item.getError());
        }
    }

    public record Detail(ImportView importView, List<StudentGradeView> students, List<CourseGradeView> errors) {}
    /** 不落库的换算预览：上传即算，便于先核对绩点与智育折算分。 */
    public record Preview(int totalRows, int validRows, int errorRows, int studentCount,
                          List<StudentGradeView> students, List<CourseGradeView> errors) {}
    public record Precheck(boolean hasConfirmedImport, Long latestImportId, String status, int studentCount,
                           BigDecimal averageGpa) {}

    private final EvaluationGradeImportRepository imports;
    private final EvaluationCourseGradeRepository courseGrades;
    private final EvaluationStudentGradeRepository studentGrades;
    private final EvaluationStudentRepository students;
    private final EvaluationAuditRepository audits;
    private final EvaluationAccess access;
    private final EvaluationAuditService auditLog;
    private final GradeWorkbookParser parser = new GradeWorkbookParser();

    public GradeImportService(EvaluationGradeImportRepository imports, EvaluationCourseGradeRepository courseGrades,
                              EvaluationStudentGradeRepository studentGrades, EvaluationStudentRepository students,
                              EvaluationAuditRepository audits, EvaluationAccess access,
                              EvaluationAuditService auditLog) {
        this.imports = imports; this.courseGrades = courseGrades; this.studentGrades = studentGrades;
        this.students = students; this.audits = audits; this.access = access; this.auditLog = auditLog;
    }

    @Transactional
    public Detail upload(String academicYear, String className, String term, MultipartFile file) {
        access.requirePeriodAdmin();
        String year = text(academicYear, 32, "学年");
        String clazz = text(className, 128, "班级");
        access.requireClassAccess(clazz);
        String normalizedTerm = term(term);
        require(!students.findByClassName(clazz).isEmpty(), "该班级暂无学生档案，请先维护学生档案");
        String filename = requireXlsx(file);
        GradeSheetParser.ParsedSheet sheet = validateStudents(readSheet(file), clazz);
        ensureImportable(sheet);
        return persist(year, clazz, normalizedTerm, filename, sheet, "辅导员导入班级成绩文件");
    }

    /**
     * 网页端手动录入成绩：不依赖 .xlsx 文件，按模板的 7 列逐行提交，
     * 与文件导入共用同一套解析、校验、聚合与审计口径，落库后同样先进入 PARSED 待确认。
     */
    @Transactional
    public Detail manual(ManualGradeRequest request) {
        access.requirePeriodAdmin();
        if (request == null) throw BizException.badRequest("请填写要录入的成绩");
        String year = text(request.academicYear(), 32, "学年");
        String clazz = text(request.className(), 128, "班级");
        access.requireClassAccess(clazz);
        String normalizedTerm = term(request.term());
        require(!students.findByClassName(clazz).isEmpty(), "该班级暂无学生档案，请先维护学生档案");
        List<List<String>> sheet = manualSheet(request.rows());
        GradeSheetParser.ParsedSheet parsed;
        try {
            parsed = parser.parseSheet(sheet);
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw BizException.badRequest("解析手动录入的成绩失败：" + ex.getMessage());
        }
        parsed = validateStudents(parsed, clazz);
        ensureImportable(parsed);
        int dataRows = parsed.totalRows();
        return persist(year, clazz, normalizedTerm, "手动录入（" + dataRows + " 行）", parsed,
                "辅导员在网页端手动录入班级成绩");
    }

    /** 把手动录入的行拼成与模板一致的表头 + 数据行，空行直接跳过。 */
    private static List<List<String>> manualSheet(List<ManualGradeRequest.Row> rows) {
        if (rows == null || rows.isEmpty()) throw BizException.badRequest("请至少录入一条成绩");
        if (rows.size() > MAX_MANUAL_ROWS)
            throw BizException.badRequest("手动录入最多支持 " + MAX_MANUAL_ROWS + " 行，请分批提交");
        List<List<String>> sheet = new ArrayList<>();
        sheet.add(MANUAL_HEADERS);
        int kept = 0;
        for (ManualGradeRequest.Row row : rows) {
            if (row == null) continue;
            List<String> values = new ArrayList<>(MANUAL_HEADERS.size());
            values.add(clean(row.studentNumber(), 64));
            values.add(clean(row.studentName(), 128));
            values.add(clean(row.courseCode(), 64));
            values.add(clean(row.courseName(), 255));
            values.add(clean(row.credit(), 32));
            values.add(clean(row.score(), 32));
            values.add(clean(row.note(), 255));
            if (values.stream().allMatch(String::isBlank)) continue;
            sheet.add(values);
            kept++;
        }
        if (kept == 0) throw BizException.badRequest("请至少录入一条成绩");
        return sheet;
    }

    private static String clean(String value, int max) {
        if (value == null) return "";
        String trimmed = value.trim();
        return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
    }

    /** 批次、课程行、学生汇总与审计的统一落库入口：文件导入与手动录入完全复用。 */
    private Detail persist(String year, String clazz, String term, String filename,
                           GradeSheetParser.ParsedSheet sheet, String auditReason) {
        rejectDuplicate(year, clazz, term, sheet);
        EvaluationGradeImport batch = new EvaluationGradeImport();
        batch.setAcademicYear(year);
        batch.setClassName(clazz);
        batch.setTerm(term);
        batch.setOriginalFilename(filename);
        batch.setStatus(GradeImportStatus.PARSED);
        batch.setTotalRows(sheet.totalRows());
        int valid = (int) sheet.rows().stream().filter(GradeSheetParser.ParsedRow::included).count();
        batch.setValidRows(valid);
        batch.setErrorRows(sheet.totalRows() - valid);
        batch.setUploadedBy(access.current().id());
        batch.setCreatedAt(Instant.now());
        batch.setErrorSummary(errorSummary(sheet.rows()));
        batch = imports.save(batch);

        List<EvaluationCourseGrade> courses = new ArrayList<>();
        for (GradeSheetParser.ParsedRow row : sheet.rows()) {
            EvaluationCourseGrade course = new EvaluationCourseGrade();
            course.setImportId(batch.getId());
            course.setRowNumber(row.rowNumber());
            course.setStudentNumber(row.studentNumber());
            course.setStudentName(row.studentName());
            course.setCourseCode(row.courseCode());
            course.setCourseName(row.courseName());
            course.setCredit(row.credit());
            course.setScore(row.score());
            course.setRawScore(row.rawScore());
            course.setGradePoint(row.gradePoint());
            course.setNote(row.note());
            course.setIncluded(row.included());
            course.setError(row.error());
            courses.add(course);
        }
        courseGrades.saveAll(courses);

        Map<String, Aggregate> aggregates = aggregate(sheet.rows(), clazz);
        List<EvaluationStudentGrade> summaries = new ArrayList<>();
        for (Aggregate aggregate : aggregates.values()) summaries.add(aggregate.toEntity(batch.getId(), clazz));
        studentGrades.saveAll(summaries);
        batch.setUnknownStudents((int) summaries.stream().filter(item -> item.getMatchedStudentId() == null).count());
        imports.save(batch);

        audit("GRADE_IMPORTED", "importId=" + batch.getId() + " file=" + filename + " rows=" + batch.getTotalRows()
                + " valid=" + batch.getValidRows() + " errors=" + batch.getErrorRows());
        auditLog.record(AuditEntry.of(AuditOperation.GRADE_IMPORTED)
                .object(AuditObjectType.GRADE_IMPORT, batch.getId())
                .academicYear(year)
                .after(AuditSnapshots.json(AuditSnapshots.gradeImport(batch)))
                .reason(auditReason)
                .remark("来源=" + filename + "；有效行=" + batch.getValidRows() + "；错误行=" + batch.getErrorRows()));
        return detail(batch.getId());
    }

    /**
     * 导入记录查重：同一学年 + 班级 + 学期下，若已存在未删除且内容完全相同的批次
     * （包括待确认与已确认），直接拒绝，避免同批成绩被反复导入产生重复记录。
     *
     * <p>只按“纳入统计的课程行”比较（学号、课程代码、课程、学分、折算后成绩），
     * 与文件名、行顺序无关；内容有更正的重新导入仍然允许，作为新的版本批次。</p>
     */
    private void rejectDuplicate(String year, String clazz, String term, GradeSheetParser.ParsedSheet sheet) {
        String incoming = fingerprintParsed(sheet.rows());
        for (EvaluationGradeImport existing : imports.findActiveByScope(year, clazz)) {
            if (!term.equals(existing.getTerm())) continue;
            if (existing.getStatus() == GradeImportStatus.FAILED) continue;
            List<EvaluationCourseGrade> stored = courseGrades.findByImportIdOrderByRowNumberAsc(existing.getId());
            if (!incoming.equals(fingerprintStored(stored))) continue;
            String status = existing.getStatus() == GradeImportStatus.CONFIRMED ? "已确认" : "待确认";
            throw BizException.conflict("该学年、班级、学期已存在内容完全相同的成绩批次 #" + existing.getId()
                    + "（" + status + "），不能重复导入；如成绩有更正，请修改文件内容后重新导入");
        }
    }

    private static String fingerprintParsed(List<GradeSheetParser.ParsedRow> rows) {
        List<String> lines = new ArrayList<>();
        for (GradeSheetParser.ParsedRow row : rows) {
            if (row.included()) lines.add(rowKey(row.studentNumber(), row.courseCode(), row.courseName(),
                    row.credit(), row.score()));
        }
        return digest(lines);
    }

    private static String fingerprintStored(List<EvaluationCourseGrade> rows) {
        List<String> lines = new ArrayList<>();
        for (EvaluationCourseGrade row : rows) {
            if (row.isIncluded()) lines.add(rowKey(row.getStudentNumber(), row.getCourseCode(), row.getCourseName(),
                    row.getCredit(), row.getScore()));
        }
        return digest(lines);
    }

    /** 一行成绩的规范键：数值去掉多余小数位，保证 4 与 4.00、优秀与 95.00 视为同一成绩。 */
    private static String rowKey(String studentNumber, String courseCode, String courseName,
                                 BigDecimal credit, BigDecimal score) {
        return String.join("\u0001",
                clean(studentNumber, 64), clean(courseCode, 64), clean(courseName, 255),
                number(credit), number(score));
    }

    private static String number(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    private static String digest(List<String> lines) {
        Collections.sort(lines);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(String.join("\n", lines).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    /**
     * 只做综测换算预览，不写批次与成绩表：用于上传教务系统成绩单后先核对结果，
     * 也便于在尚未维护学生档案时试算。班级可空，为空时仅按学号匹配档案。
     */
    @Transactional(readOnly = true)
    public Preview preview(String className, MultipartFile file) {
        access.requirePeriodAdmin();
        requireXlsx(file);
        GradeSheetParser.ParsedSheet sheet = readSheet(file);
        String clazz = className == null || className.isBlank() ? null : className.trim();
        if (clazz != null) access.requireClassAccess(clazz);
        if (clazz != null) sheet = validateStudents(sheet, clazz);
        ensureImportable(sheet);
        Map<String, Aggregate> aggregates = aggregate(sheet.rows(), clazz);
        List<StudentGradeView> students = aggregates.values().stream().map(Aggregate::toView).toList();
        List<CourseGradeView> errors = sheet.rows().stream()
                .filter(row -> !row.included())
                .map(GradeImportService::courseView)
                .toList();
        int valid = (int) sheet.rows().stream().filter(GradeSheetParser.ParsedRow::included).count();
        return new Preview(sheet.totalRows(), valid, sheet.totalRows() - valid, students.size(), students, errors);
    }

    @Transactional
    public Detail confirm(Long id) {
        access.requirePeriodAdmin();
        EvaluationGradeImport batch = imports.findById(id).orElseThrow(() -> BizException.notFound("成绩导入批次"));
        access.requireClassAccess(batch.getClassName());
        if (batch.getStatus() == GradeImportStatus.FAILED)
            throw BizException.badRequest("解析失败的批次不能确认，请重新上传");
        if (batch.getStatus() != GradeImportStatus.CONFIRMED) {
            var before = AuditSnapshots.gradeImport(batch);
            batch.setStatus(GradeImportStatus.CONFIRMED);
            batch.setConfirmedAt(Instant.now());
            imports.save(batch);
            audit("GRADE_CONFIRMED", "importId=" + id + " scope=" + batch.getAcademicYear() + " · "
                    + batch.getClassName() + " · " + batch.getTerm());
            var after = AuditSnapshots.gradeImport(batch);
            auditLog.record(AuditEntry.of(AuditOperation.GRADE_CONFIRMED)
                    .object(AuditObjectType.GRADE_IMPORT, id)
                    .academicYear(batch.getAcademicYear())
                    .before(AuditSnapshots.json(before)).after(AuditSnapshots.json(after))
                    .changes(AuditSnapshots.diff(before, after))
                    .reason("辅导员确认成绩批次，作为建周期前基础数据")
                    .remark("范围=" + batch.getAcademicYear() + " · " + batch.getClassName() + " · " + batch.getTerm()));
        }
        return detail(id);
    }

    @Transactional(readOnly = true)
    public List<ImportView> list(String academicYear, String className) {
        access.requirePeriodAdmin();
        List<EvaluationGradeImport> rows;
        if (academicYear != null && !academicYear.isBlank() && className != null && !className.isBlank()) {
            access.requireClassAccess(className.trim());
            rows = imports.findActiveByScope(academicYear.trim(), className.trim());
        } else rows = imports.findActive(org.springframework.data.domain.PageRequest.of(0, 100));
        // 班主任在未指定班级时只看绑定班级的批次。
        return rows.stream().filter(item -> access.canAccessClass(item.getClassName()))
                .map(ImportView::from).toList();
    }

    @Transactional(readOnly = true)
    public Detail detail(Long id) {
        access.requirePeriodAdmin();
        EvaluationGradeImport batch = imports.findById(id).orElseThrow(() -> BizException.notFound("成绩导入批次"));
        access.requireClassAccess(batch.getClassName());
        if (batch.isDeleted()) throw BizException.notFound("成绩导入批次");
        List<CourseGradeView> errors = courseGrades.findByImportIdOrderByRowNumberAsc(id).stream()
                .filter(item -> !item.isIncluded())
                .map(CourseGradeView::from)
                .toList();
        List<StudentGradeView> summaries = studentGrades.findByImportIdOrderByStudentNumberAsc(id).stream()
                .map(StudentGradeView::from)
                .toList();
        return new Detail(ImportView.from(batch), summaries, errors);
    }

    @Transactional
    public void delete(Long id, String reason) {
        access.requirePeriodAdmin();
        EvaluationGradeImport batch = imports.findById(id).orElseThrow(() -> BizException.notFound("成绩导入批次"));
        access.requireClassAccess(batch.getClassName());
        if (batch.isDeleted()) throw BizException.notFound("成绩导入批次");
        if (batch.getStatus() == GradeImportStatus.CONFIRMED)
            throw BizException.badRequest("已确认的成绩批次不可删除，请重新导入新版本");
        String why = text(reason, 1000, "删除原因");
        var before = AuditSnapshots.gradeImport(batch);
        batch.setDeleted(true);
        batch.setDeletedAt(Instant.now());
        batch.setDeletedBy(access.current().id());
        batch.setDeleteReason(why);
        imports.save(batch);
        var after = AuditSnapshots.gradeImport(batch);
        audit("GRADE_DELETED", "importId=" + id + " file=" + batch.getOriginalFilename() + " reason=" + why);
        auditLog.record(AuditEntry.of(AuditOperation.DELETE_GRADE_IMPORT)
                .object(AuditObjectType.GRADE_IMPORT, id)
                .academicYear(batch.getAcademicYear())
                .before(AuditSnapshots.json(before)).after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason(why)
                .remark("成绩批次软删除，课程行与学生汇总物理保留"));
    }

    @Transactional(readOnly = true)
    public Precheck precheck(String academicYear, String className, String term) {
        access.requirePeriodAdmin();
        String year = text(academicYear, 32, "学年");
        String clazz = text(className, 128, "班级");
        access.requireClassAccess(clazz);
        String normalizedTerm = term(term);
        List<EvaluationGradeImport> batches = confirmedBatches(year, clazz, normalizedTerm);
        if (batches.isEmpty()) return new Precheck(false, null, "NONE", 0, null);
        // 同一学生取最新已确认批次中的成绩，实现“重复学号 = 覆盖更新”，其他学生保留。
        Map<Long, EvaluationStudentGrade> latestByStudent = new LinkedHashMap<>();
        for (EvaluationGradeImport batch : batches) {
            for (EvaluationStudentGrade grade : studentGrades.findByImportIdOrderByStudentNumberAsc(batch.getId())) {
                if (grade.getMatchedStudentId() != null) latestByStudent.putIfAbsent(grade.getMatchedStudentId(), grade);
            }
        }
        List<EvaluationStudentGrade> summaries = new ArrayList<>(latestByStudent.values());
        BigDecimal average = summaries.isEmpty() ? null : summaries.stream()
                .map(EvaluationStudentGrade::getWeightedGpa)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(summaries.size()), 4, RoundingMode.HALF_UP);
        return new Precheck(true, batches.get(0).getId(), batches.get(0).getStatus().name(), summaries.size(), average);
    }

    /** 已确认批次（按上传时间倒序）：优先本学期，其次全学年，最后任意学期作为兜底。 */
    private List<EvaluationGradeImport> confirmedBatches(String year, String clazz, String term) {
        List<EvaluationGradeImport> rows = imports.findActiveAllByTermAndStatus(
                year, clazz, term, GradeImportStatus.CONFIRMED);
        if (rows.isEmpty() && term != null && !"全学年".equals(term))
            rows = imports.findActiveAllByTermAndStatus(year, clazz, "全学年", GradeImportStatus.CONFIRMED);
        if (rows.isEmpty())
            rows = imports.findActiveByScope(year, clazz).stream()
                    .filter(item -> item.getStatus() == GradeImportStatus.CONFIRMED)
                    .toList();
        return rows;
    }

    /**
     * 按所选班级的学生档案校验学号：学号为空或不在该班档案中的成绩行标记为问题行
     * （保留原行号与错误原因，供前端逐行展示），其余行照常参与导入。
     */
    private GradeSheetParser.ParsedSheet validateStudents(GradeSheetParser.ParsedSheet sheet, String className) {
        java.util.Set<String> roster = new java.util.HashSet<>();
        for (EvaluationStudent student : students.findByClassName(className)) {
            if (student.getStudentNumber() != null) roster.add(student.getStudentNumber().trim());
        }
        List<GradeSheetParser.ParsedRow> rows = new ArrayList<>();
        for (GradeSheetParser.ParsedRow row : sheet.rows()) {
            if (!row.included() || roster.contains(row.studentNumber() == null ? "" : row.studentNumber().trim())) {
                rows.add(row);
                continue;
            }
            String number = row.studentNumber() == null ? "" : row.studentNumber().trim();
            rows.add(new GradeSheetParser.ParsedRow(row.rowNumber(), row.studentNumber(), row.studentName(),
                    row.courseCode(), row.courseName(), row.credit(), row.score(), row.rawScore(), row.note(),
                    null, false, "学号不在该班级学生档案中：" + number));
        }
        return new GradeSheetParser.ParsedSheet(sheet.totalRows(), rows);
    }

    /** 至少要有 1 行有效成绩才允许生成批次；全部无效时把问题行号与原因一并返回。 */
    private static void ensureImportable(GradeSheetParser.ParsedSheet sheet) {
        if (sheet.rows().stream().anyMatch(GradeSheetParser.ParsedRow::included)) return;
        String summary = errorSummary(sheet.rows()).replace('\n', '；');
        throw BizException.badRequest("没有可导入的有效成绩行" + (summary.isBlank() ? "" : "：" + summary));
    }

    private Map<String, Aggregate> aggregate(List<GradeSheetParser.ParsedRow> rows, String className) {
        Map<String, Aggregate> aggregates = new LinkedHashMap<>();
        for (GradeSheetParser.ParsedRow row : rows) {
            if (!row.included()) continue;
            Aggregate aggregate = aggregates.computeIfAbsent(row.studentNumber(),
                    number -> new Aggregate(number, row.studentName(), matchedStudentId(number, className)));
            aggregate.courseCount++;
            aggregate.credits = aggregate.credits.add(row.credit());
            aggregate.scoreSum = aggregate.scoreSum.add(row.score().multiply(row.credit()));
            aggregate.pointSum = aggregate.pointSum.add(row.gradePoint().multiply(row.credit()));
        }
        return aggregates;
    }

    private Long matchedStudentId(String studentNumber, String className) {
        var found = students.findByStudentNumber(studentNumber);
        if (className == null) return found.map(EvaluationStudent::getId).orElse(null);
        return found
                .filter(student -> className.equals(student.getClassName()))
                .map(EvaluationStudent::getId)
                .orElse(null);
    }

    private static CourseGradeView courseView(GradeSheetParser.ParsedRow row) {
        return new CourseGradeView(row.rowNumber(), row.studentNumber(), row.studentName(), row.courseCode(),
                row.courseName(), row.credit(), row.rawScore(), row.score(), row.note(), row.included(), row.error());
    }

    private static String requireXlsx(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_FILE_BYTES)
            throw BizException.badRequest("成绩文件大小应在 1 字节至 10MB 之间");
        String filename = safeFilename(file.getOriginalFilename());
        if (!filename.toLowerCase(Locale.ROOT).endsWith(".xlsx"))
            throw BizException.badRequest("仅支持 .xlsx 成绩文件，请先另存为 Excel 工作簿");
        return filename;
    }

    private GradeSheetParser.ParsedSheet readSheet(MultipartFile file) {
        try (InputStream input = file.getInputStream()) {
            return parser.parse(input);
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw BizException.badRequest("读取成绩文件失败：" + ex.getMessage());
        }
    }

    private static String errorSummary(List<GradeSheetParser.ParsedRow> rows) {
        StringBuilder builder = new StringBuilder();
        int count = 0;
        long totalErrors = rows.stream().filter(row -> !row.included()).count();
        for (var row : rows) {
            if (row.included()) continue;
            if (count >= 20) break;
            String line = "第" + row.rowNumber() + "行 " + row.studentNumber() + " " + row.courseName() + "：" + row.error();
            if (builder.length() + line.length() + 1 > MAX_ERROR_SUMMARY) break;
            if (builder.length() > 0) builder.append('\n');
            builder.append(line);
            count++;
        }
        if (totalErrors > count) {
            if (builder.length() > 0) builder.append('\n');
            builder.append("……共 ").append(totalErrors).append(" 条错误，仅显示前 ").append(count).append(" 条");
        }
        return builder.toString();
    }

    private void audit(String action, String detail) {
        EvaluationAudit audit = new EvaluationAudit();
        var user = access.current();
        audit.setActorUserId(user.id());
        audit.setActorAccount(user.account());
        audit.setActorName(user.name());
        audit.setAction(action);
        audit.setDetail(detail.length() > 4000 ? detail.substring(0, 4000) : detail);
        audit.setCreatedAt(Instant.now());
        audits.save(audit);
    }

    private static String text(String value, int max, String name) {
        if (value == null || value.isBlank()) throw BizException.badRequest(name + "不能为空");
        String trimmed = value.trim();
        if (trimmed.length() > max) throw BizException.badRequest(name + "超出长度限制");
        return trimmed;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw BizException.badRequest(message);
    }

    private static String term(String value) {
        if (value == null || value.isBlank()) return DEFAULT_TERM;
        String trimmed = value.trim();
        if (trimmed.length() > 16) throw BizException.badRequest("学期超出长度限制");
        return trimmed;
    }

    private static String safeFilename(String original) {
        String name = original == null ? "" : original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).trim();
        return name.isEmpty() ? "grades.xlsx" : (name.length() > 255 ? name.substring(name.length() - 255) : name);
    }

    private static final class Aggregate {
        private final String studentNumber;
        private final String studentName;
        private final Long matchedStudentId;
        private int courseCount;
        private BigDecimal credits = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        private BigDecimal scoreSum = BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        private BigDecimal pointSum = BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);

        private Aggregate(String studentNumber, String studentName, Long matchedStudentId) {
            this.studentNumber = studentNumber; this.studentName = studentName; this.matchedStudentId = matchedStudentId;
        }

        private StudentGradeView toView() {
            BigDecimal average = GpaCalculator.weightedAverage(scoreSum, credits);
            return new StudentGradeView(matchedStudentId, studentNumber, studentName, courseCount, credits,
                    average, GpaCalculator.weightedGpa(pointSum, credits), GpaCalculator.academicScore(average));
        }

        private EvaluationStudentGrade toEntity(Long importId, String className) {
            EvaluationStudentGrade grade = new EvaluationStudentGrade();
            grade.setImportId(importId);
            grade.setMatchedStudentId(matchedStudentId);
            grade.setStudentNumber(studentNumber);
            grade.setStudentName(studentName);
            grade.setClassName(className);
            grade.setCourseCount(courseCount);
            grade.setTotalCredits(credits);
            grade.setWeightedAverage(GpaCalculator.weightedAverage(scoreSum, credits));
            grade.setWeightedGpa(GpaCalculator.weightedGpa(pointSum, credits));
            grade.setAcademicScore(GpaCalculator.academicScore(grade.getWeightedAverage()));
            return grade;
        }
    }
}
