package com.example.one_stop_network.survey.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.AuditEntry;
import com.example.one_stop_network.evaluation.audit.AuditObjectType;
import com.example.one_stop_network.evaluation.audit.AuditOperation;
import com.example.one_stop_network.evaluation.audit.EvaluationAuditService;
import com.example.one_stop_network.evaluation.export.SubmissionListExcelWriter;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import com.example.one_stop_network.survey.dto.SurveyReportView;
import com.example.one_stop_network.survey.entity.Survey;
import com.example.one_stop_network.survey.entity.SurveyAnswer;
import com.example.one_stop_network.survey.entity.SurveyFile;
import com.example.one_stop_network.survey.entity.SurveyQuestion;
import com.example.one_stop_network.survey.entity.SurveyResponse;
import com.example.one_stop_network.survey.enums.QuestionType;
import com.example.one_stop_network.survey.enums.SurveyResponseStatus;
import com.example.one_stop_network.survey.export.SurveyExportNaming;
import com.example.one_stop_network.survey.report.SurveyChartRenderer;
import com.example.one_stop_network.survey.repository.SurveyAnswerRepository;
import com.example.one_stop_network.survey.repository.SurveyFileRepository;
import com.example.one_stop_network.survey.repository.SurveyQuestionRepository;
import com.example.one_stop_network.survey.repository.SurveyRepository;
import com.example.one_stop_network.survey.repository.SurveyResponseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 问卷统计报表（5.x 结果可视化与权限）。
 *
 * <p>职责：</p>
 * <ul>
 *   <li>按题聚合：单选/多选选项人数、打分题均值与分值分布、填空题原文、文件题附件数；</li>
 *   <li>图表渲染：饼图 / 柱状图 / 直方图由 {@link SurveyChartRenderer} 输出 PNG，带问卷名称与
 *       生成时间水印；</li>
 *   <li>导出：单图 PNG 与「图表 + 统计汇总表」ZIP 包；</li>
 *   <li>权限：仅问卷创建者本人与管理员；按创建者维度隔离，A 问卷创建者看不到 B 问卷；</li>
 *   <li>审计：查看与下载分别写 SURVEY_REPORT_VIEWED / SURVEY_REPORT_EXPORTED。</li>
 * </ul>
 *
 * <p>统计口径：只计已提交（SUBMITTED）答卷，草稿与已撤回不计入。</p>
 */
@Service
public class SurveyReportService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final int MAX_FILE_NAME = 80;

    private final SurveyRepository surveyRepository;
    private final SurveyQuestionRepository questionRepository;
    private final SurveyResponseRepository responseRepository;
    private final SurveyAnswerRepository answerRepository;
    private final SurveyFileRepository fileRepository;
    private final CurrentUserResolver currentUserResolver;
    private final EvaluationAuditService auditLog;
    private final ObjectMapper objectMapper;

    public SurveyReportService(SurveyRepository surveyRepository,
                               SurveyQuestionRepository questionRepository,
                               SurveyResponseRepository responseRepository,
                               SurveyAnswerRepository answerRepository,
                               SurveyFileRepository fileRepository,
                               CurrentUserResolver currentUserResolver,
                               EvaluationAuditService auditLog,
                               ObjectMapper objectMapper) {
        this.surveyRepository = surveyRepository;
        this.questionRepository = questionRepository;
        this.responseRepository = responseRepository;
        this.answerRepository = answerRepository;
        this.fileRepository = fileRepository;
        this.currentUserResolver = currentUserResolver;
        this.auditLog = auditLog;
        this.objectMapper = objectMapper;
    }

    /** 导出文件（文件名 + 二进制内容），由控制器负责 Content-Disposition。 */
    public record ExportFile(String filename, byte[] content) {
    }

    /* ==================== 统计 ==================== */

    /** 报表：仅问卷创建者与管理员可查看；每次查看写审计日志。 */
    @Transactional
    public SurveyReportView report(Long surveyId) {
        Snapshot snapshot = load(surveyId);
        assertCanView(snapshot.survey());
        writeAudit(AuditOperation.SURVEY_REPORT_VIEWED, snapshot.survey(),
                "查看统计图表，共 " + snapshot.submitted().size() + " 份有效答卷");
        return snapshot.view();
    }

    /* ==================== 图片导出 ==================== */

    /**
     * 单题图表 PNG。
     *
     * @param type      PIE / BAR / HISTOGRAM；缺省时按题型给默认值（选择=PIE，打分=HISTOGRAM）
     * @param binSize   直方图组距（1~分数跨度）
     * @param rotate    饼图起始角度（-360~360）
     * @param barWidth  柱宽占刻度带比例（0.2~0.9）
     * @param watermark 下载图默认带水印；页面预览传 false 避免遮挡
     * @param download  仅下载动作写审计；页面预览不记 EXPORTED，避免噪声
     */
    @Transactional
    public ExportFile exportImage(Long surveyId, Long questionId, String type,
                                  Integer binSize, Integer rotate, Double barWidth,
                                  boolean watermark, boolean download, String requestedName) {
        Snapshot snapshot = load(surveyId);
        Survey survey = snapshot.survey();
        assertCanView(survey);
        SurveyQuestion question = snapshot.questions().stream()
                .filter(q -> q.getId().equals(questionId))
                .findFirst()
                .orElseThrow(() -> BizException.notFound("题目"));
        SurveyReportView.QuestionReport report = snapshot.view().questions().stream()
                .filter(q -> q.questionId().equals(questionId))
                .findFirst()
                .orElseThrow(() -> BizException.notFound("题目统计"));

        String chartType = resolveChartType(question, type);
        String generatedAt = STAMP.format(Instant.now().atZone(ZONE));
        String typeLabel = snapshot.typeLabel(question);

        byte[] png = switch (chartType) {
            case "PIE" -> SurveyChartRenderer.pie(survey.getTitle(), questionTitle(question), typeLabel,
                    new LinkedHashMap<>(report.optionCounts()), report.answeredCount(), generatedAt, watermark,
                    clamp(rotate == null ? 0 : rotate, -360, 360));
            case "BAR" -> SurveyChartRenderer.bar(survey.getTitle(), questionTitle(question), typeLabel,
                    new LinkedHashMap<>(report.optionCounts()), report.answeredCount(), generatedAt, watermark,
                    clamp(barWidth == null ? 0.55 : barWidth, 0.2, 0.9));
            case "HISTOGRAM" -> {
                int min = report.scoreMin() == null ? 1 : report.scoreMin();
                int max = report.scoreMax() == null ? 5 : report.scoreMax();
                Map<Integer, Long> distribution = new LinkedHashMap<>();
                if (report.scoreDistribution() != null) {
                    report.scoreDistribution().forEach(bin -> distribution.put(bin.score(), bin.count()));
                }
                int step = clamp(binSize == null ? 1 : binSize, 1, Math.max(1, max - min));
                yield SurveyChartRenderer.histogram(survey.getTitle(), questionTitle(question), typeLabel,
                        min, max, distribution, report.answeredCount(),
                        report.averageScore() == null ? 0 : report.averageScore(),
                        generatedAt, watermark, step);
            }
            default -> throw BizException.badRequest("不支持的图表类型");
        };

        String fileName = SurveyExportNaming.withExtension(
                SurveyExportNaming.resolveBaseName(requestedName, survey.getTitle(), Instant.now()), ".png");
        if (download) {
            writeExportAudit(survey, requestedName, fileName,
                    "下载图表：" + questionTitle(question) + "（" + chartLabel(chartType) + "）");
        }
        return new ExportFile(fileName, png);
    }

    /* ==================== 表格 / 打包导出 ==================== */

    /** 导出问卷统计报表（Excel）：按题输出选项人数 / 占比、均分、填空原文。 */
    @Transactional
    public ExportFile exportStatistics(Long surveyId, String requestedName) {
        Snapshot snapshot = load(surveyId);
        Survey survey = snapshot.survey();
        assertCanView(survey);
        Instant now = Instant.now();
        String fileName = SurveyExportNaming.withExtension(
                SurveyExportNaming.resolveBaseName(requestedName, survey.getTitle(), now), ".xlsx");
        byte[] content = statisticsWorkbook(snapshot, now);
        writeExportAudit(survey, requestedName, fileName, "导出问卷统计报表");
        return new ExportFile(fileName, content);
    }

    /** 导出答卷清单（Excel）：每份已提交答卷一行，逐题展开作答内容。 */
    @Transactional
    public ExportFile exportResponses(Long surveyId, String requestedName) {
        Snapshot snapshot = load(surveyId);
        Survey survey = snapshot.survey();
        assertCanView(survey);
        Instant now = Instant.now();
        String fileName = SurveyExportNaming.withExtension(
                SurveyExportNaming.resolveBaseName(requestedName, survey.getTitle(), now), ".xlsx");
        byte[] content = responsesWorkbook(snapshot, now);
        writeExportAudit(survey, requestedName, fileName,
                "导出答卷清单，共 " + snapshot.submitted().size() + " 份");
        return new ExportFile(fileName, content);
    }

    /** 导出全部图表图片（ZIP）：每题一张 PNG，包内文件统一前缀并自动编号。 */
    @Transactional
    public ExportFile exportCharts(Long surveyId, String requestedName) {
        Snapshot snapshot = load(surveyId);
        Survey survey = snapshot.survey();
        assertCanView(survey);
        Instant now = Instant.now();
        String base = SurveyExportNaming.resolveBaseName(requestedName, survey.getTitle(), now);
        String fileName = SurveyExportNaming.withExtension(base, ".zip");
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            int sequence = 1;
            for (SurveyQuestion question : snapshot.questions()) {
                byte[] png = defaultChartPng(snapshot, question);
                if (png == null) continue;
                zip.putNextEntry(new ZipEntry(SurveyExportNaming.withSequence(base, sequence++,
                        "第" + question.getSortOrder() + "题-" + questionTitle(question), ".png")));
                zip.write(png);
                zip.closeEntry();
            }
            if (sequence == 1) throw BizException.badRequest("当前问卷没有可导出的统计图表");
            zip.finish();
            writeExportAudit(survey, requestedName, fileName,
                    "导出图表图片，共 " + (sequence - 1) + " 张");
            return new ExportFile(fileName, out.toByteArray());
        } catch (IOException ex) {
            throw new IllegalStateException("图表打包失败", ex);
        }
    }

    /**
     * 批量打包导出：统计报表 + 答卷清单 + 全部图表图片放在同一个 ZIP 内，
     * 包内文件统一使用「自定义名称_序号_内容」命名，便于归档与对账。
     */
    @Transactional
    public ExportFile exportPackage(Long surveyId, String requestedName) {
        Snapshot snapshot = load(surveyId);
        Survey survey = snapshot.survey();
        assertCanView(survey);
        Instant now = Instant.now();
        String base = SurveyExportNaming.resolveBaseName(requestedName, survey.getTitle(), now);
        String fileName = SurveyExportNaming.withExtension(base, ".zip");
        String generatedAt = STAMP.format(now.atZone(ZONE));
        int chartCount = 0;
        int sequence = 1;

        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry(SurveyExportNaming.withSequence(base, sequence++, "统计报表", ".xlsx")));
            zip.write(statisticsWorkbook(snapshot, now));
            zip.closeEntry();

            zip.putNextEntry(new ZipEntry(SurveyExportNaming.withSequence(base, sequence++, "答卷清单", ".xlsx")));
            zip.write(responsesWorkbook(snapshot, now));
            zip.closeEntry();

            for (SurveyQuestion question : snapshot.questions()) {
                byte[] png = defaultChartPng(snapshot, question);
                if (png == null) continue;
                chartCount++;
                zip.putNextEntry(new ZipEntry(SurveyExportNaming.withSequence(base, sequence++,
                        "第" + question.getSortOrder() + "题-" + questionTitle(question), ".png")));
                zip.write(png);
                zip.closeEntry();
            }

            zip.putNextEntry(new ZipEntry(SurveyExportNaming.withSequence(base, sequence, "说明", ".txt")));
            zip.write(buildReadme(snapshot, generatedAt, chartCount).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();

            zip.finish();
            writeExportAudit(survey, requestedName, fileName,
                    "批量打包导出：统计报表 + 答卷清单 + 图表 " + chartCount + " 张");
            return new ExportFile(fileName, out.toByteArray());
        } catch (IOException ex) {
            throw new IllegalStateException("批量打包导出失败", ex);
        }
    }

    /** 每题一张默认图表（选择=PIE、打分=HISTOGRAM）；文字题 / 文件题不生成图表。 */
    private byte[] defaultChartPng(Snapshot snapshot, SurveyQuestion question) {
        SurveyReportView.QuestionReport report = findReport(snapshot, question.getId());
        String chartType = defaultChartType(question);
        if (chartType == null || report == null) return null;
        String generatedAt = STAMP.format(Instant.now().atZone(ZONE));
        return switch (chartType) {
            case "PIE" -> SurveyChartRenderer.pie(snapshot.survey().getTitle(), questionTitle(question),
                    snapshot.typeLabel(question), new LinkedHashMap<>(report.optionCounts()),
                    report.answeredCount(), generatedAt, true, 0);
            case "HISTOGRAM" -> {
                int min = report.scoreMin() == null ? 1 : report.scoreMin();
                int max = report.scoreMax() == null ? 5 : report.scoreMax();
                Map<Integer, Long> distribution = new LinkedHashMap<>();
                if (report.scoreDistribution() != null) {
                    report.scoreDistribution().forEach(bin -> distribution.put(bin.score(), bin.count()));
                }
                yield SurveyChartRenderer.histogram(snapshot.survey().getTitle(), questionTitle(question),
                        snapshot.typeLabel(question), min, max, distribution, report.answeredCount(),
                        report.averageScore() == null ? 0 : report.averageScore(), generatedAt, true, 1);
            }
            default -> null;
        };
    }

    private byte[] statisticsWorkbook(Snapshot snapshot, Instant now) {
        Survey survey = snapshot.survey();
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of(survey.getTitle() + " 问卷统计报表"));
        rows.add(List.of("导出人：" + displayName(snapshot) + "    导出时间：" + STAMP.format(now.atZone(ZONE))));
        rows.add(List.of("有效答卷：" + snapshot.submitted().size() + " 份（仅统计已提交答卷，不含草稿与已撤回）"));
        rows.add(List.of("说明：选择题按选项人数统计，多选题占比之和可能超过 100%；打分题附均分。"));
        rows.add(List.of("题号", "题目", "题型", "有效作答", "统计项", "人数", "占比", "均分"));
        for (SurveyReportView.QuestionReport report : snapshot.view().questions()) {
            boolean hasCounts = report.optionCounts() != null && !report.optionCounts().isEmpty();
            boolean hasDistribution = report.scoreDistribution() != null && !report.scoreDistribution().isEmpty();
            if (hasCounts) {
                long total = report.optionCounts().values().stream().mapToLong(Long::longValue).sum();
                for (Map.Entry<String, Long> entry : report.optionCounts().entrySet()) {
                    rows.add(List.of(report.sortOrder() + "", report.questionTitle(), typeLabel(report.type()),
                            report.answeredCount() + "", entry.getKey(), entry.getValue() + "",
                            percent(entry.getValue(), total), score(report.averageScore())));
                }
            } else if (hasDistribution) {
                long total = report.scoreDistribution().stream().mapToLong(SurveyReportView.ScoreBin::count).sum();
                for (SurveyReportView.ScoreBin bin : report.scoreDistribution()) {
                    rows.add(List.of(report.sortOrder() + "", report.questionTitle(), typeLabel(report.type()),
                            report.answeredCount() + "", bin.score() + " 分", bin.count() + "",
                            percent(bin.count(), total), score(report.averageScore())));
                }
            } else if (report.texts() != null && !report.texts().isEmpty()) {
                for (String text : report.texts()) {
                    rows.add(List.of(report.sortOrder() + "", report.questionTitle(), typeLabel(report.type()),
                            report.answeredCount() + "", "填写内容", "", "", text));
                }
            } else {
                rows.add(List.of(report.sortOrder() + "", report.questionTitle(), typeLabel(report.type()),
                        report.answeredCount() + "", report.fileCount() > 0 ? "附件数" : "无作答",
                        report.fileCount() + "", "", ""));
            }
        }
        return SubmissionListExcelWriter.workbook("统计报表", rows,
                new SubmissionListExcelWriter.Metadata(displayName(snapshot), survey.getTitle() + "统计报表",
                        "问卷统计报表；" + survey.getTitle(), now));
    }

    private byte[] responsesWorkbook(Snapshot snapshot, Instant now) {
        Survey survey = snapshot.survey();
        List<SurveyQuestion> questions = snapshot.questions();
        Map<Long, List<SurveyAnswer>> answersByResponse = new LinkedHashMap<>();
        for (SurveyAnswer answer : snapshot.answers()) {
            answersByResponse.computeIfAbsent(answer.getResponseId(), key -> new ArrayList<>()).add(answer);
        }
        Map<Long, String> fileNames = resolveFileNames(snapshot);

        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of(survey.getTitle() + " 答卷清单"));
        rows.add(List.of("导出人：" + displayName(snapshot) + "    导出时间：" + STAMP.format(now.atZone(ZONE))));
        rows.add(List.of("共 " + snapshot.submitted().size() + " 份已提交答卷"));
        rows.add(List.of("说明：文件题以附件文件名列出，附件正文不随清单导出。"));
        List<String> headers = new ArrayList<>(List.of("序号", "答卷人", "学号", "状态", "提交时间"));
        for (SurveyQuestion question : questions) headers.add(questionTitle(question));
        rows.add(headers);

        int index = 0;
        for (SurveyResponse response : snapshot.submitted()) {
            index++;
            List<String> row = new ArrayList<>();
            row.add(String.valueOf(index));
            row.add(response.getRespondentName() == null ? "" : response.getRespondentName());
            row.add(response.getStudentNo() == null ? "" : response.getStudentNo());
            row.add(response.getStatus() == null ? "已提交" : response.getStatus().getLabel());
            row.add(response.getSubmittedAt() == null ? "" : STAMP.format(response.getSubmittedAt().atZone(ZONE)));
            Map<Long, SurveyAnswer> byQuestion = new LinkedHashMap<>();
            for (SurveyAnswer answer : answersByResponse.getOrDefault(response.getId(), List.of())) {
                byQuestion.put(answer.getQuestionId(), answer);
            }
            for (SurveyQuestion question : questions) {
                row.add(answerText(byQuestion.get(question.getId()), question, fileNames));
            }
            rows.add(row);
        }
        return SubmissionListExcelWriter.workbook("答卷清单", rows,
                new SubmissionListExcelWriter.Metadata(displayName(snapshot), survey.getTitle() + "答卷清单",
                        "问卷答卷清单；" + survey.getTitle(), now));
    }

    private Map<Long, String> resolveFileNames(Snapshot snapshot) {
        Set<Long> ids = new HashSet<>();
        for (SurveyAnswer answer : snapshot.answers()) {
            ids.addAll(parseIds(answer.getFileIds()));
        }
        if (ids.isEmpty()) return Map.of();
        Map<Long, String> names = new LinkedHashMap<>();
        for (SurveyFile file : fileRepository.findByIdInAndSurveyId(ids, snapshot.survey().getId())) {
            names.put(file.getId(), file.getFilename());
        }
        return names;
    }

    private String answerText(SurveyAnswer answer, SurveyQuestion question, Map<Long, String> fileNames) {
        if (answer == null) return "";
        if (question.getType() == QuestionType.SINGLE_CHOICE) {
            List<String> options = parseOptions(question.getOptions());
            Integer index = answer.getOptionIndex();
            return index != null && index >= 0 && index < options.size() ? options.get(index) : "";
        }
        if (question.getType() == QuestionType.MULTI_CHOICE) {
            List<String> options = parseOptions(question.getOptions());
            List<String> picked = new ArrayList<>();
            for (Integer index : parseIndexes(answer.getOptionIndexes())) {
                if (index != null && index >= 0 && index < options.size()) picked.add(options.get(index));
            }
            return String.join("、", picked);
        }
        if (question.getType() == QuestionType.TEXT) {
            return answer.getTextContent() == null ? "" : answer.getTextContent();
        }
        if (question.getType() == QuestionType.SCORE) {
            return answer.getScoreValue() == null ? "" : answer.getScoreValue() + " 分";
        }
        if (question.getType() == QuestionType.FILE) {
            List<String> names = new ArrayList<>();
            for (Long id : parseIds(answer.getFileIds())) {
                names.add(fileNames.getOrDefault(id, "附件#" + id));
            }
            return String.join("、", names);
        }
        return "";
    }

    private void writeExportAudit(Survey survey, String requestedName, String fileName, String detail) {
        String custom = requestedName == null || requestedName.isBlank()
                ? "未填写（使用默认命名）"
                : requestedName;
        writeAudit(AuditOperation.SURVEY_REPORT_EXPORTED, survey,
                detail + "；自定义名称：" + custom + "；实际文件名：" + fileName);
    }

    private static String percent(long value, long total) {
        return String.format(Locale.ROOT, "%.1f%%", total <= 0 ? 0 : value * 100.0 / total);
    }

    private static String score(Double value) {
        return value == null ? "" : String.format(Locale.ROOT, "%.2f", value);
    }

    private static String displayName(Snapshot snapshot) {
        String name = snapshot.view().generatedBy();
        return name == null || name.isBlank() ? "未知用户" : name;
    }

    /* ==================== 聚合 ==================== */

    private record Snapshot(Survey survey, List<SurveyQuestion> questions,
                            List<SurveyResponse> submitted, List<SurveyAnswer> answers,
                            SurveyReportView view) {

        String typeLabel(SurveyQuestion question) {
            return question.getType() == null ? "问卷题目" : question.getType().getLabel();
        }
    }

    private Snapshot load(Long surveyId) {
        Survey survey = surveyRepository.findById(surveyId)
                .orElseThrow(() -> BizException.notFound("问卷"));
        List<SurveyQuestion> questions = questionRepository.findBySurveyIdOrderBySortOrderAsc(surveyId);
        List<SurveyResponse> submitted = responseRepository.findBySurveyIdOrderByIdDesc(surveyId).stream()
                .filter(r -> r.getStatus() == SurveyResponseStatus.SUBMITTED)
                .toList();
        Set<Long> submittedIds = new HashSet<>();
        submitted.forEach(r -> submittedIds.add(r.getId()));

        List<SurveyAnswer> answers = List.of();
        if (!questions.isEmpty()) {
            List<Long> questionIds = questions.stream().map(SurveyQuestion::getId).toList();
            answers = answerRepository.findByQuestionIdIn(questionIds).stream()
                    .filter(a -> submittedIds.contains(a.getResponseId()))
                    .toList();
        }
        Map<Long, List<SurveyAnswer>> byQuestion = new LinkedHashMap<>();
        for (SurveyAnswer answer : answers) {
            byQuestion.computeIfAbsent(answer.getQuestionId(), key -> new ArrayList<>()).add(answer);
        }

        List<SurveyReportView.QuestionReport> reports = new ArrayList<>();
        for (int i = 0; i < questions.size(); i++) {
            SurveyQuestion question = questions.get(i);
            reports.add(buildQuestionReport(question, i + 1,
                    byQuestion.getOrDefault(question.getId(), List.of())));
        }

        CurrentUser user = currentUserResolver.requireCurrentUser();
        SurveyReportView view = new SurveyReportView(survey.getId(), survey.getTitle(), submitted.size(),
                Instant.now(), user.name(), reports);
        return new Snapshot(survey, questions, submitted, answers, view);
    }

    private SurveyReportView.QuestionReport buildQuestionReport(SurveyQuestion question, int sortOrder,
                                                               List<SurveyAnswer> answers) {
        QuestionType type = question.getType();
        List<String> options = parseOptions(question.getOptions());
        LinkedHashMap<String, Long> counts = new LinkedHashMap<>();
        for (String option : options) {
            counts.put(option, 0L);
        }

        long answered = 0;
        Double average = null;
        List<SurveyReportView.ScoreBin> distribution = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        long fileCount = 0;
        List<String> chartTypes = new ArrayList<>();

        if (type == QuestionType.SINGLE_CHOICE || type == QuestionType.MULTI_CHOICE) {
            chartTypes.add("PIE");
            chartTypes.add("BAR");
            for (SurveyAnswer answer : answers) {
                if (type == QuestionType.SINGLE_CHOICE) {
                    Integer index = answer.getOptionIndex();
                    if (index == null) continue;
                    answered++;
                    if (index >= 0 && index < options.size()) {
                        counts.merge(options.get(index), 1L, Long::sum);
                    }
                } else {
                    Set<Integer> picked = parseIndexes(answer.getOptionIndexes());
                    if (picked.isEmpty()) continue;
                    answered++;
                    for (Integer index : picked) {
                        if (index >= 0 && index < options.size()) {
                            counts.merge(options.get(index), 1L, Long::sum);
                        }
                    }
                }
            }
        } else if (type == QuestionType.SCORE) {
            chartTypes.add("HISTOGRAM");
            int min = question.getScoreMin() == null ? 1 : question.getScoreMin();
            int max = question.getScoreMax() == null ? 5 : question.getScoreMax();
            long[] buckets = new long[Math.max(1, max - min + 1)];
            long sum = 0;
            for (SurveyAnswer answer : answers) {
                Integer score = answer.getScoreValue();
                if (score == null) continue;
                answered++;
                sum += score;
                int index = score - min;
                if (index >= 0 && index < buckets.length) buckets[index]++;
            }
            if (answered > 0) {
                average = Math.round((double) sum / answered * 100.0) / 100.0;
            }
            for (int score = min; score <= max; score++) {
                distribution.add(new SurveyReportView.ScoreBin(score,
                        buckets[Math.max(0, Math.min(buckets.length - 1, score - min))]));
            }
        } else if (type == QuestionType.TEXT) {
            for (SurveyAnswer answer : answers) {
                String text = answer.getTextContent();
                if (text == null || text.isBlank()) continue;
                answered++;
                texts.add(text);
            }
        } else if (type == QuestionType.FILE) {
            for (SurveyAnswer answer : answers) {
                List<Long> ids = parseIds(answer.getFileIds());
                if (ids.isEmpty()) continue;
                answered++;
                fileCount += ids.size();
            }
        }

        return new SurveyReportView.QuestionReport(question.getId(), sortOrder, questionTitle(question),
                type == null ? null : type.name(), options.size(), answered, counts,
                question.getScoreMin(), question.getScoreMax(), average, distribution, texts, fileCount,
                chartTypes);
    }

    private static SurveyReportView.QuestionReport findReport(Snapshot snapshot, Long questionId) {
        return snapshot.view().questions().stream()
                .filter(q -> q.questionId().equals(questionId))
                .findFirst()
                .orElse(null);
    }

    private String defaultChartType(SurveyQuestion question) {
        if (question.getType() == QuestionType.SINGLE_CHOICE || question.getType() == QuestionType.MULTI_CHOICE) {
            return "PIE";
        }
        if (question.getType() == QuestionType.SCORE) return "HISTOGRAM";
        return null;
    }

    private String resolveChartType(SurveyQuestion question, String requested) {
        String type = requested == null ? "" : requested.trim().toUpperCase(Locale.ROOT);
        boolean choice = question.getType() == QuestionType.SINGLE_CHOICE
                || question.getType() == QuestionType.MULTI_CHOICE;
        if (type.isEmpty()) {
            String fallback = defaultChartType(question);
            if (fallback == null) throw BizException.badRequest("该题型不生成图表");
            return fallback;
        }
        if (choice && (type.equals("PIE") || type.equals("BAR"))) return type;
        if (question.getType() == QuestionType.SCORE && type.equals("HISTOGRAM")) return type;
        throw BizException.badRequest("该题型不支持该图表类型");
    }

    private static String chartLabel(String type) {
        return switch (type) {
            case "PIE" -> "饼图";
            case "BAR" -> "柱状图";
            case "HISTOGRAM" -> "直方图";
            default -> type;
        };
    }

    private static String questionTitle(SurveyQuestion question) {
        return question.getTitle() == null || question.getTitle().isBlank()
                ? "第 " + question.getSortOrder() + " 题"
                : question.getTitle();
    }

    /* ==================== 汇总表 / 说明 ==================== */

    private String buildSummaryCsv(Snapshot snapshot) {
        StringBuilder csv = new StringBuilder("\uFEFF");
        csv.append("题号,题目,题型,有效作答,统计项,人数,占比,平均分\n");
        for (SurveyReportView.QuestionReport report : snapshot.view().questions()) {
            if (report.optionCounts() != null && !report.optionCounts().isEmpty()) {
                long total = report.optionCounts().values().stream().mapToLong(Long::longValue).sum();
                for (Map.Entry<String, Long> entry : report.optionCounts().entrySet()) {
                    double pct = total <= 0 ? 0 : 100.0 * entry.getValue() / total;
                    csv.append(csvRow(report.sortOrder() + "", report.questionTitle(),
                            typeLabel(report.type()), report.answeredCount() + "",
                            entry.getKey(), entry.getValue() + "",
                            String.format(Locale.ROOT, "%.1f%%", pct),
                            report.averageScore() == null ? "" : String.format(Locale.ROOT, "%.2f", report.averageScore())));
                }
            } else if (report.scoreDistribution() != null && !report.scoreDistribution().isEmpty()) {
                long total = report.scoreDistribution().stream()
                        .mapToLong(SurveyReportView.ScoreBin::count).sum();
                for (SurveyReportView.ScoreBin bin : report.scoreDistribution()) {
                    double pct = total <= 0 ? 0 : 100.0 * bin.count() / total;
                    csv.append(csvRow(report.sortOrder() + "", report.questionTitle(),
                            typeLabel(report.type()), report.answeredCount() + "",
                            bin.score() + " 分", bin.count() + "",
                            String.format(Locale.ROOT, "%.1f%%", pct),
                            report.averageScore() == null ? "" : String.format(Locale.ROOT, "%.2f", report.averageScore())));
                }
            } else if (report.texts() != null && !report.texts().isEmpty()) {
                for (String text : report.texts()) {
                    csv.append(csvRow(report.sortOrder() + "", report.questionTitle(),
                            typeLabel(report.type()), report.answeredCount() + "",
                            "填写内容", "", "", "\"" + text + "\""));
                }
            } else {
                csv.append(csvRow(report.sortOrder() + "", report.questionTitle(),
                        typeLabel(report.type()), report.answeredCount() + "",
                        report.fileCount() > 0 ? "附件数" : "无作答", String.valueOf(report.fileCount()), "", ""));
            }
        }
        return csv.toString();
    }

    private static String typeLabel(String type) {
        if (type == null) return "";
        return switch (type) {
            case "SINGLE_CHOICE" -> "单选题";
            case "MULTI_CHOICE" -> "多选题";
            case "TEXT" -> "填空题";
            case "SCORE" -> "打分题";
            case "FILE" -> "文件上传题";
            default -> type;
        };
    }

    private static String csvRow(String... cells) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(escapeCsv(cells[i]));
        }
        sb.append('\n');
        return sb.toString();
    }

    private static String escapeCsv(String cell) {
        String value = cell == null ? "" : cell;
        if (value.startsWith("\"") && value.endsWith("\"") && value.length() >= 2) {
            // 已经手动加过引号的文本内容，只补内部转义
            String inner = value.substring(1, value.length() - 1).replace("\"", "\"\"");
            return "\"" + inner + "\"";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private String buildReadme(Snapshot snapshot, String generatedAt, int chartCount) {
        return """
                问卷统计图表导出说明
                ====================

                问卷名称：%s
                问卷创建者：%s
                生成时间：%s
                有效答卷：%d 份（仅统计已提交答卷，草稿与已撤回不计入）

                包内包含：
                - 图表/：每题一张默认图表（单选/多选=饼图，打分=直方图），共 %d 张，均带问卷名称与生成时间水印；
                - 统计汇总表.csv：选项人数、占比、均分、填空原文与附件数，UTF-8（带 BOM）；
                - 说明.txt：本文件。

                图表参数（饼图起始角度、柱状图柱宽、直方图组距）可在页面拖拽变量条调整后再单独下载。
                数据权限：仅问卷创建者与管理员可见；查看与下载均写入审计日志。
                """.formatted(snapshot.survey().getTitle(), snapshot.survey().getCreatorName(),
                generatedAt, snapshot.submitted().size(), chartCount);
    }

    /* ==================== 权限 / 审计 / 工具 ==================== */

    private CurrentUser assertCanView(Survey survey) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        boolean admin = user.hasRole(RoleType.ADMIN) || user.hasRole(RoleType.SUPER_ADMIN);
        boolean creator = survey.getCreatorId() != null && survey.getCreatorId().equals(user.id());
        if (!admin && !creator) {
            throw BizException.forbidden("统计图表仅问卷创建者与管理员可查看");
        }
        return user;
    }

    private void writeAudit(AuditOperation operation, Survey survey, String remark) {
        auditLog.record(AuditEntry.of(operation)
                .object(AuditObjectType.SURVEY, survey.getId())
                .remark(remark));
    }

    private List<String> parseOptions(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            String[] values = objectMapper.readValue(json, String[].class);
            return values == null ? List.of() : List.of(values);
        } catch (RuntimeException ex) {
            return List.of();
        }
    }

    private Set<Integer> parseIndexes(String json) {
        if (json == null || json.isBlank()) return Set.of();
        try {
            Integer[] values = objectMapper.readValue(json, Integer[].class);
            return values == null ? Set.of() : new HashSet<>(List.of(values));
        } catch (RuntimeException ex) {
            return Set.of();
        }
    }

    private List<Long> parseIds(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            Long[] values = objectMapper.readValue(json, Long[].class);
            return values == null ? List.of() : List.of(values);
        } catch (RuntimeException ex) {
            return List.of();
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String sanitize(String raw) {
        String value = raw == null ? "" : raw.trim();
        value = value.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]", "_").replaceAll("\\s+", " ");
        if (value.isEmpty()) value = "问卷";
        if (value.length() > MAX_FILE_NAME) value = value.substring(0, MAX_FILE_NAME);
        return value;
    }
}
