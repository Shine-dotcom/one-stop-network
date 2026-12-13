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
import java.time.Instant;
import java.util.ArrayList;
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
        GradeSheetParser.ParsedSheet sheet = readSheet(file);
        if (sheet.rows().stream().noneMatch(GradeSheetParser.ParsedRow::included))
            throw BizException.badRequest("未解析到有效成绩行，请检查学号、课程、学分和成绩列");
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
        if (parsed.rows().stream().noneMatch(GradeSheetParser.ParsedRow::included))
            throw BizException.badRequest("未解析到有效成绩行，请检查学号、课程、学分和成绩");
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
     * 只做综测换算预览，不写批次与成绩表：用于上传教务系统成绩单后先核对结果，
     * 也便于在尚未维护学生档案时试算。班级可空，为空时仅按学号匹配档案。
     */
    @Transactional(readOnly = true)
    public Preview preview(String className, MultipartFile file) {
        access.requirePeriodAdmin();
        requireXlsx(file);
        GradeSheetParser.ParsedSheet sheet = readSheet(file);
        if (sheet.rows().stream().noneMatch(GradeSheetParser.ParsedRow::included))
            throw BizException.badRequest("未解析到有效成绩行，请检查学号、课程、学分和成绩列");
        String clazz = className == null || className.isBlank() ? null : className.trim();
        if (clazz != null) access.requireClassAccess(clazz);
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
        var latest = imports.findActiveLatest(year, clazz, normalizedTerm, GradeImportStatus.CONFIRMED,
                org.springframework.data.domain.PageRequest.of(0, 1)).stream().findFirst();
        if (latest.isEmpty()) return new Precheck(false, null, "NONE", 0, null);
        List<EvaluationStudentGrade> summaries = studentGrades.findByImportIdOrderByStudentNumberAsc(latest.get().getId());
        BigDecimal average = summaries.isEmpty() ? null : summaries.stream()
                .map(EvaluationStudentGrade::getWeightedGpa)
                .filter(java.util.Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(summaries.size()), 4, RoundingMode.HALF_UP);
        return new Precheck(true, latest.get().getId(), latest.get().getStatus().name(), summaries.size(), average);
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
