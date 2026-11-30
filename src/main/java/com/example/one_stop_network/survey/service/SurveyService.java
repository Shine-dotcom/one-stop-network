package com.example.one_stop_network.survey.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.AuditEntry;
import com.example.one_stop_network.evaluation.audit.AuditObjectType;
import com.example.one_stop_network.evaluation.audit.AuditOperation;
import com.example.one_stop_network.evaluation.audit.EvaluationAuditService;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import com.example.one_stop_network.survey.dto.ReorderRequest;
import com.example.one_stop_network.survey.dto.SurveyCloseRequest;
import com.example.one_stop_network.survey.dto.SurveyDeadlineRequest;
import com.example.one_stop_network.survey.dto.SurveyRequest;
import com.example.one_stop_network.survey.dto.SurveyValidationView;
import com.example.one_stop_network.survey.dto.SurveyView;
import com.example.one_stop_network.survey.entity.Survey;
import com.example.one_stop_network.survey.entity.SurveyQuestion;
import com.example.one_stop_network.survey.enums.QuestionType;
import com.example.one_stop_network.survey.enums.ScoreStyle;
import com.example.one_stop_network.survey.enums.SurveyStatus;
import com.example.one_stop_network.survey.repository.SurveyAnswerRepository;
import com.example.one_stop_network.survey.repository.SurveyFileRepository;
import com.example.one_stop_network.survey.repository.SurveyQuestionRepository;
import com.example.one_stop_network.survey.repository.SurveyRepository;
import com.example.one_stop_network.survey.repository.SurveyResponseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 问卷创建、编排与发布。
 *
 * 规则要点（5.x 题目编排）：
 * - 题目顺序：拖拽后按 sortOrder 持久化；独立的 reorder 接口支持边拖边保存，
 *   已发布问卷调整顺序后只影响之后开始作答的学生，已提交答卷按 questionId 关联，不回改；
 * - 题型：创建时选定，编辑既有题目时不允许转换；
 * - 编辑采用按 id 原地更新，不删除重建，避免已作答数据错位；
 * - 发布前统一校验：题目非空、单选/多选至少两个非空选项、打分范围合法、文件题限制合法。
 */
@Service
public class SurveyService {

    /** 文件上传题支持的类型：图片 / PDF 走水印，其余文档原样留存。 */
    static final Set<String> SUPPORTED_FILE_TYPES = Set.of(
            "png", "jpg", "jpeg", "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "zip");

    private static final int MAX_QUESTIONS = 200;
    private static final int MAX_OPTIONS = 50;
    private static final String DEFAULT_FILE_TYPES = "png,jpg,jpeg,pdf";
    /** 审计日志中的时间展示统一按北京时间。 */
    private static final DateTimeFormatter AUDIT_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Shanghai"));

    private final SurveyRepository surveyRepository;
    private final SurveyQuestionRepository questionRepository;
    private final SurveyResponseRepository responseRepository;
    private final SurveyAnswerRepository answerRepository;
    private final SurveyFileRepository fileRepository;
    private final CurrentUserResolver currentUserResolver;
    private final ObjectMapper objectMapper;
    private final EvaluationAuditService auditLog;

    public SurveyService(SurveyRepository surveyRepository,
                         SurveyQuestionRepository questionRepository,
                         SurveyResponseRepository responseRepository,
                         SurveyAnswerRepository answerRepository,
                         SurveyFileRepository fileRepository,
                         CurrentUserResolver currentUserResolver,
                         ObjectMapper objectMapper,
                         EvaluationAuditService auditLog) {
        this.surveyRepository = surveyRepository;
        this.questionRepository = questionRepository;
        this.responseRepository = responseRepository;
        this.answerRepository = answerRepository;
        this.fileRepository = fileRepository;
        this.currentUserResolver = currentUserResolver;
        this.objectMapper = objectMapper;
        this.auditLog = auditLog;
    }

    /** 列表：管理员看全部；其他人看自己创建的（全部状态）+ 已发布的问卷。 */
    @Transactional(readOnly = true)
    public List<SurveyView> list() {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        Map<Long, Survey> surveys = new LinkedHashMap<>();
        if (!isAdmin(user)) {
            surveyRepository.findByCreatorIdOrderByIdDesc(user.id()).forEach(s -> surveys.put(s.getId(), s));
        }
        surveyRepository.findByStatusOrderByIdDesc(SurveyStatus.PUBLISHED)
                .forEach(s -> surveys.putIfAbsent(s.getId(), s));
        if (isAdmin(user)) {
            surveyRepository.findAllByOrderByIdDesc().forEach(s -> surveys.putIfAbsent(s.getId(), s));
        }
        return surveys.values().stream()
                .map(s -> toView(s, true))
                .toList();
    }

    /** 详情：创建者 / 管理员始终可见；已发布（含已关闭）问答对所有登录用户可见。 */
    @Transactional(readOnly = true)
    public SurveyView get(Long id) {
        Survey survey = surveyRepository.findById(id)
                .orElseThrow(() -> BizException.notFound("问卷"));
        CurrentUser user = currentUserResolver.requireCurrentUser();
        boolean owner = survey.getCreatorId().equals(user.id());
        boolean viewable = owner || isAdmin(user)
                || survey.getStatus() == SurveyStatus.PUBLISHED
                || survey.getStatus() == SurveyStatus.CLOSED;
        if (!viewable) {
            throw BizException.forbidden("问卷仅创建者与管理员可见");
        }
        return toView(survey, true);
    }

    @Transactional
    public SurveyView create(SurveyRequest req) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        requireTitle(req.title());
        Survey survey = new Survey();
        applyHeader(survey, req);
        survey.setCreatorId(user.id());
        survey.setCreatorName(user.name());
        survey.setStatus(SurveyStatus.DRAFT);
        surveyRepository.save(survey);
        saveQuestions(survey, req);
        return toView(survey, true);
    }

    /**
     * 编辑草稿：题目按 id 原地更新 / 新增 / 删除，顺序按请求的数组下标重写。
     * 已提交过的题目不允许删除；已有题型不允许更改。
     */
    @Transactional
    public SurveyView update(Long id, SurveyRequest req) {
        Survey survey = requireOwnerOrAdmin(id);
        if (survey.getStatus() != SurveyStatus.DRAFT) {
            throw BizException.badRequest("仅草稿问卷可编辑，已发布问卷只支持调整题目顺序");
        }
        requireTitle(req.title());
        applyHeader(survey, req);
        saveQuestions(survey, req);
        return toView(survey, true);
    }

    /** 拖拽排序 / 批量上移下移：草稿与已发布问卷都可用。 */
    @Transactional
    public SurveyView reorder(Long id, ReorderRequest req) {
        Survey survey = requireOwnerOrAdmin(id);
        if (survey.getStatus() == SurveyStatus.CLOSED) {
            throw BizException.badRequest("已关闭问卷不可调整题目顺序");
        }
        List<Long> ids = req == null ? null : req.questionIds();
        if (ids == null || ids.isEmpty()) {
            throw BizException.badRequest("缺少题目顺序");
        }
        List<SurveyQuestion> questions = questionRepository.findBySurveyIdOrderBySortOrderAsc(id);
        Set<Long> expected = questions.stream().map(SurveyQuestion::getId).collect(Collectors.toCollection(LinkedHashSet::new));
        Set<Long> actual = new LinkedHashSet<>(ids);
        if (actual.size() != ids.size() || ids.size() != expected.size() || !actual.equals(expected)) {
            throw BizException.badRequest("题目顺序与当前问卷不一致，请刷新后重试");
        }
        Map<Long, SurveyQuestion> byId = questions.stream()
                .collect(Collectors.toMap(SurveyQuestion::getId, q -> q));
        for (int i = 0; i < ids.size(); i++) {
            SurveyQuestion question = byId.get(ids.get(i));
            question.setSortOrder(i + 1);
            questionRepository.save(question);
        }
        return toView(survey, true);
    }

    /** 发布：发布前逐题校验，未通过项汇总后阻断发布。 */
    @Transactional
    public void publish(Long id) {
        Survey survey = requireOwnerOrAdmin(id);
        if (survey.getStatus() == SurveyStatus.PUBLISHED) {
            throw BizException.badRequest("问卷已发布");
        }
        if (survey.getStatus() == SurveyStatus.CLOSED) {
            throw BizException.badRequest("已关闭问卷不可重新发布");
        }
        if (survey.isDeadlineReached(Instant.now())) {
            throw BizException.badRequest("截止时间已过，请先延长截止时间再发布");
        }
        SurveyValidationView result = SurveyValidationView.of(collectIssues(survey));
        if (!result.valid()) {
            String detail = result.issues().stream()
                    .filter(i -> SurveyValidationView.LEVEL_ERROR.equals(i.level()))
                    .map(i -> "第 " + i.sortOrder() + " 题" + i.message())
                    .collect(Collectors.joining("；"));
            throw BizException.badRequest("发布校验未通过：" + detail);
        }
        survey.setStatus(SurveyStatus.PUBLISHED);
        survey.setPublishTime(Instant.now());
    }

    /** 物理删除：题目、答卷、答案、上传文件同步清除。 */
    @Transactional
    public void delete(Long id) {
        Survey survey = requireOwnerOrAdmin(id);
        List<Long> responseIds = responseRepository.findBySurveyIdOrderByIdDesc(id)
                .stream().map(r -> r.getId()).toList();
        if (!responseIds.isEmpty()) {
            answerRepository.deleteByResponseIdIn(responseIds);
        }
        responseRepository.deleteBySurveyId(id);
        fileRepository.deleteBySurveyId(id);
        questionRepository.deleteBySurveyId(id);
        surveyRepository.delete(survey);
    }

    /**
     * 管理员延长截止时间：新时间须晚于当前时间与原截止时间；已到截止时间自动关闭的问卷
     * 延长期限后重新进入进行中，对全部学生统一生效，已提交答卷不受影响。
     */
    @Transactional
    public SurveyView extendDeadline(Long id, SurveyDeadlineRequest req) {
        Survey survey = requireOwnerOrAdmin(id);
        if (survey.getStatus() == SurveyStatus.DRAFT) {
            throw BizException.badRequest("草稿问卷请在编辑中调整截止时间");
        }
        Instant deadline = parseDeadline(req == null ? null : req.deadline());
        if (deadline == null) {
            throw BizException.badRequest("请填写新的截止时间");
        }
        if (!Instant.now().isBefore(deadline)) {
            throw BizException.badRequest("新的截止时间必须晚于当前时间");
        }
        if (survey.getDeadline() != null && !survey.getDeadline().isBefore(deadline)) {
            throw BizException.badRequest("新的截止时间需晚于原截止时间；如需立即停止接收请使用提前关闭");
        }
        String before = snapshot(survey);
        String previousDeadline = formatTime(survey.getDeadline());
        survey.setDeadline(deadline);
        boolean reopened = survey.getStatus() == SurveyStatus.CLOSED;
        if (reopened) {
            survey.setStatus(SurveyStatus.PUBLISHED);
        }
        surveyRepository.save(survey);
        auditLog.record(AuditEntry.of(AuditOperation.SURVEY_DEADLINE_EXTENDED)
                .object(AuditObjectType.SURVEY, id)
                .before(before)
                .after(snapshot(survey))
                .changes("截止时间 " + previousDeadline + " → " + formatTime(deadline)
                        + (reopened ? "；状态 已结束 → 进行中" : ""))
                .reason(trimReason(req.reason(), "管理员延长截止时间")));
        return toView(survey, true);
    }

    /** 管理员提前关闭：立即停止接收答卷，已提交答卷完整保留。 */
    @Transactional
    public SurveyView closeEarly(Long id, SurveyCloseRequest req) {
        Survey survey = requireOwnerOrAdmin(id);
        if (survey.getStatus() != SurveyStatus.PUBLISHED) {
            throw BizException.badRequest("仅进行中的问卷可提前关闭");
        }
        String before = snapshot(survey);
        survey.setStatus(SurveyStatus.CLOSED);
        surveyRepository.save(survey);
        auditLog.record(AuditEntry.of(AuditOperation.SURVEY_CLOSED_EARLY)
                .object(AuditObjectType.SURVEY, id)
                .before(before)
                .after(snapshot(survey))
                .changes("状态 进行中 → 已结束；截止时间不早于操作时刻")
                .reason(trimReason(req == null ? null : req.reason(), "管理员提前关闭")));
        return toView(survey, true);
    }

    /** 定时任务用：已到截止时间、仍处于发布状态的问卷 ID。 */
    @Transactional(readOnly = true)
    public List<Long> listExpiredSurveyIds() {
        return surveyRepository.findByStatusAndDeadlineBefore(SurveyStatus.PUBLISHED, Instant.now())
                .stream().map(Survey::getId).toList();
    }

    /** 定时任务用：单个问卷到截止时间自动关闭，并写入系统审计日志。 */
    @Transactional
    public void autoCloseOne(Long id) {
        surveyRepository.findById(id).ifPresent(survey -> {
            if (survey.getStatus() != SurveyStatus.PUBLISHED || !survey.isDeadlineReached(Instant.now())) {
                return;
            }
            String before = snapshot(survey);
            survey.setStatus(SurveyStatus.CLOSED);
            surveyRepository.save(survey);
            auditLog.record(AuditEntry.of(AuditOperation.SURVEY_AUTO_CLOSED)
                    .object(AuditObjectType.SURVEY, survey.getId())
                    .before(before)
                    .after(snapshot(survey))
                    .changes("到达截止时间，状态 进行中 → 已结束")
                    .system());
        });
    }

    /** 审计用问卷状态快照（状态 + 截止时间）。 */
    private static String snapshot(Survey survey) {
        return "status=" + survey.getStatus().name() + ", deadline=" + formatTime(survey.getDeadline());
    }

    private static String formatTime(Instant time) {
        return time == null ? "未设置" : AUDIT_TIME.format(time);
    }

    private static String trimReason(String reason, String fallback) {
        if (reason == null || reason.isBlank()) return fallback;
        String trimmed = reason.trim();
        return trimmed.length() > 1000 ? trimmed.substring(0, 1000) : trimmed;
    }

    /** 校验当前登录人是否问卷创建者或管理员。 */
    void assertOwnerOrAdmin(Survey survey, CurrentUser user) {
        if (!isAdmin(user) && !survey.getCreatorId().equals(user.id())) {
            throw BizException.forbidden("问卷仅创建者与管理员可操作");
        }
    }

    // ------------------------------------------------------------------
    // 题目保存与校验
    // ------------------------------------------------------------------

    /**
     * 按请求顺序保存题目：带 id 的原地更新，无 id 的新建，缺失的删除（有作答则拒绝）。
     */
    private void saveQuestions(Survey survey, SurveyRequest req) {
        List<SurveyRequest.QuestionItem> items = req.questions() == null ? List.of() : req.questions();
        if (items.size() > MAX_QUESTIONS) {
            throw BizException.badRequest("单份问卷最多 " + MAX_QUESTIONS + " 道题");
        }
        List<SurveyQuestion> existing = survey.getId() == null
                ? List.of()
                : questionRepository.findBySurveyIdOrderBySortOrderAsc(survey.getId());
        Map<Long, SurveyQuestion> remaining = existing.stream()
                .collect(Collectors.toMap(SurveyQuestion::getId, q -> q, (a, b) -> a, LinkedHashMap::new));

        Set<Long> seen = new LinkedHashSet<>();
        List<SurveyQuestion> saved = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            SurveyRequest.QuestionItem item = items.get(i);
            if (item == null) continue;
            SurveyQuestion question;
            if (item.id() == null) {
                question = new SurveyQuestion();
                question.setSurvey(survey);
            } else {
                question = remaining.remove(item.id());
                if (question == null) {
                    throw BizException.badRequest("题目 #" + item.id() + " 不属于当前问卷");
                }
                if (!seen.add(item.id())) {
                    throw BizException.badRequest("题目重复提交");
                }
                if (item.type() != null && item.type() != question.getType()) {
                    throw BizException.badRequest("题型选定后不可直接转换，请新建题目");
                }
            }
            applyQuestion(question, item);
            question.setSortOrder(saved.size() + 1);
            questionRepository.save(question);
            saved.add(question);
        }
        for (SurveyQuestion orphan : remaining.values()) {
            if (answerRepository.existsByQuestionId(orphan.getId())) {
                throw BizException.badRequest("题目《" + orphan.getTitle() + "》已有作答，不能删除");
            }
            questionRepository.delete(orphan);
        }
    }

    private void applyQuestion(SurveyQuestion question, SurveyRequest.QuestionItem item) {
        QuestionType type = item.type();
        if (type == null) {
            throw BizException.badRequest("请选择题型");
        }
        question.setType(type);
        question.setTitle(trimTitle(item.title()));
        question.setRequired(Boolean.TRUE.equals(item.required()));
        question.setDescription(trimTo(item.description(), 500));

        if (type == QuestionType.SINGLE_CHOICE || type == QuestionType.MULTI_CHOICE) {
            List<String> options = item.options() == null ? List.of() : item.options().stream()
                    .map(o -> o == null ? "" : o.trim())
                    .toList();
            if (options.size() > MAX_OPTIONS) {
                throw BizException.badRequest("单题最多 " + MAX_OPTIONS + " 个选项");
            }
            question.setOptions(writeJson(options));
        } else {
            question.setOptions(null);
        }

        if (type == QuestionType.SCORE) {
            int min = item.scoreMin() == null ? 1 : item.scoreMin();
            int max = item.scoreMax() == null ? 5 : item.scoreMax();
            if (min < 1 || max > 10 || min >= max) {
                throw BizException.badRequest("打分范围应在 1~10 之间，且最低分小于最高分");
            }
            question.setScoreMin(min);
            question.setScoreMax(max);
            question.setScoreStyle(item.scoreStyle() == null ? ScoreStyle.STAR : item.scoreStyle());
        } else {
            question.setScoreMin(null);
            question.setScoreMax(null);
            question.setScoreStyle(null);
        }

        if (type == QuestionType.FILE) {
            question.setAllowedFileTypes(normalizeFileTypes(item.allowedFileTypes()));
            int maxMb = item.maxFileSizeMb() == null ? 10 : item.maxFileSizeMb();
            if (maxMb < 1 || maxMb > 15) {
                throw BizException.badRequest("单个附件大小上限应在 1~15MB 之间");
            }
            question.setMaxFileSizeMb(maxMb);
            int maxFiles = item.maxFiles() == null ? 1 : item.maxFiles();
            if (maxFiles < 1 || maxFiles > 20) {
                throw BizException.badRequest("附件份数上限应在 1~20 之间");
            }
            question.setMaxFiles(maxFiles);
            question.setMultipleFiles(maxFiles > 1);
        } else {
            question.setAllowedFileTypes(null);
            question.setMaxFileSizeMb(null);
            question.setMaxFiles(null);
            question.setMultipleFiles(false);
        }
    }

    /**
     * 发布前校验（5.x.1）：逐题扫描并一次性汇总，不抛异常。
     * 前端据此列表展示、逐项定位；全部通过（无 ERROR）才允许发布。
     */
    @Transactional(readOnly = true)
    public SurveyValidationView validate(Long id) {
        Survey survey = requireOwnerOrAdmin(id);
        return SurveyValidationView.of(collectIssues(survey));
    }

    /**
     * 校验规则汇总。本问卷不设分值，题目不带权重与得分、不参与自动计分，
     * 因此不检查任何「计分规则 / 判分方式」；打分题只校验量表刻度范围。
     * ERROR 阻断发布，WARN 仅提醒（如必填题未写说明）。
     */
    private List<SurveyValidationView.Issue> collectIssues(Survey survey) {
        List<SurveyValidationView.Issue> issues = new ArrayList<>();
        List<SurveyQuestion> questions = questionRepository.findBySurveyIdOrderBySortOrderAsc(survey.getId());
        if (questions.isEmpty()) {
            issues.add(issue(null, 0, null, SurveyValidationView.LEVEL_ERROR, "至少需要一道题目才能发布"));
            return issues;
        }
        for (int i = 0; i < questions.size(); i++) {
            SurveyQuestion q = questions.get(i);
            int no = i + 1;
            Long qid = q.getId();
            String title = q.getTitle();
            if (title == null || title.isBlank()) {
                issues.add(issue(qid, no, title, SurveyValidationView.LEVEL_ERROR, "缺少题目标题"));
                // 标题为空时后续提示都指不到题，跳过该题其余检查
                continue;
            }
            QuestionType type = q.getType();
            if (type == QuestionType.SINGLE_CHOICE || type == QuestionType.MULTI_CHOICE) {
                List<String> options = readJsonList(q.getOptions());
                if (options.size() < 2) {
                    issues.add(issue(qid, no, title, SurveyValidationView.LEVEL_ERROR, "单选/多选至少需要两个选项"));
                }
                if (options.stream().anyMatch(o -> o == null || o.isBlank())) {
                    issues.add(issue(qid, no, title, SurveyValidationView.LEVEL_ERROR, "存在空白选项，请补全或删除"));
                }
            }
            if (type == QuestionType.SCORE
                    && (q.getScoreMin() == null || q.getScoreMax() == null || q.getScoreMin() >= q.getScoreMax())) {
                issues.add(issue(qid, no, title, SurveyValidationView.LEVEL_ERROR, "打分范围不合法，最低分需小于最高分"));
            }
            if (type == QuestionType.FILE) {
                if (q.getAllowedFileTypes() == null || q.getAllowedFileTypes().isBlank()) {
                    issues.add(issue(qid, no, title, SurveyValidationView.LEVEL_ERROR, "请至少允许一种文件类型"));
                }
                if (q.getMaxFileSizeMb() == null || q.getMaxFileSizeMb() < 1) {
                    issues.add(issue(qid, no, title, SurveyValidationView.LEVEL_ERROR, "单个附件大小上限不合法"));
                }
                if (q.getMaxFiles() == null || q.getMaxFiles() < 1) {
                    issues.add(issue(qid, no, title, SurveyValidationView.LEVEL_ERROR, "附件份数上限不合法"));
                }
            }
            if (Boolean.TRUE.equals(q.getRequired()) && (q.getDescription() == null || q.getDescription().isBlank())) {
                issues.add(issue(qid, no, title, SurveyValidationView.LEVEL_WARN, "必填题未填写说明，建议补充填写要求"));
            }
        }
        return issues;
    }

    private static SurveyValidationView.Issue issue(Long questionId, int sortOrder, String title,
                                                    String level, String message) {
        return new SurveyValidationView.Issue(questionId, sortOrder, title, level, message);
    }

    private String normalizeFileTypes(String raw) {
        String value = raw == null || raw.isBlank() ? DEFAULT_FILE_TYPES : raw;
        Set<String> types = Arrays.stream(value.split(","))
                .map(t -> t == null ? "" : t.trim().toLowerCase().replace("*.", "").replace(".", ""))
                .filter(t -> !t.isBlank())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        for (String type : types) {
            if (!SUPPORTED_FILE_TYPES.contains(type)) {
                throw BizException.badRequest("不支持的文件类型：" + type);
            }
        }
        if (types.isEmpty()) {
            throw BizException.badRequest("请至少允许一种文件类型");
        }
        return String.join(",", types);
    }

    private void applyHeader(Survey survey, SurveyRequest req) {
        survey.setTitle(req.title().trim());
        survey.setDescription(trimTo(req.description(), 500));
        survey.setBindStudentId(Boolean.TRUE.equals(req.bindStudentId()));
        survey.setDeadline(parseDeadline(req.deadline()));
    }

    private static void requireTitle(String title) {
        if (title == null || title.isBlank()) {
            throw BizException.badRequest("问卷标题不能为空");
        }
        if (title.trim().length() > 200) {
            throw BizException.badRequest("问卷标题不能超过 200 个字符");
        }
    }

    private static String trimTitle(String title) {
        if (title == null || title.isBlank()) {
            throw BizException.badRequest("题目不能为空");
        }
        String trimmed = title.trim();
        if (trimmed.length() > 500) {
            throw BizException.badRequest("题目不能超过 500 个字符");
        }
        return trimmed;
    }

    private static String trimTo(String value, int max) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.length() > max) {
            throw BizException.badRequest("说明不能超过 " + max + " 个字符");
        }
        return trimmed;
    }

    private static Instant parseDeadline(String deadline) {
        if (deadline == null || deadline.isBlank()) return null;
        try {
            return Instant.parse(deadline);
        } catch (Exception ex) {
            throw BizException.badRequest("截止时间格式不正确");
        }
    }

    private String writeJson(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (Exception ex) {
            throw BizException.badRequest("选项序列化失败");
        }
    }

    List<String> readJsonList(String json) {
        return parseOptions(json, objectMapper);
    }

    /** 供报表 / 答卷视图复用：把选项 JSON 还原为字符串列表，空值安全。 */
    public static List<String> parseOptions(String json, ObjectMapper mapper) {
        if (json == null || json.isBlank()) return List.of();
        try {
            String[] values = mapper.readValue(json, String[].class);
            return values == null ? List.of() : Arrays.asList(values);
        } catch (Exception ex) {
            return List.of();
        }
    }

    private Survey requireOwnerOrAdmin(Long id) {
        Survey survey = surveyRepository.findById(id)
                .orElseThrow(() -> BizException.notFound("问卷"));
        assertOwnerOrAdmin(survey, currentUserResolver.requireCurrentUser());
        return survey;
    }

    private boolean isAdmin(CurrentUser user) {
        return user.hasRole(RoleType.ADMIN) || user.hasRole(RoleType.SUPER_ADMIN);
    }

    private SurveyView toView(Survey s, boolean withQuestions) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        long responseCount = responseRepository.countBySurveyId(s.getId());
        List<SurveyQuestion> questions = withQuestions
                ? questionRepository.findBySurveyIdOrderBySortOrderAsc(s.getId())
                : List.of();
        boolean answered = !s.getCreatorId().equals(user.id())
                && responseRepository.existsBySurveyIdAndRespondentId(s.getId(), user.id());
        List<SurveyView.QuestionView> views = questions.stream()
                .map(q -> new SurveyView.QuestionView(
                        q.getId(), q.getType(), q.getTitle(), q.getSortOrder(), q.getRequired(),
                        q.getDescription(), readJsonList(q.getOptions()),
                        q.getScoreMin(), q.getScoreMax(), q.getScoreStyle(),
                        q.getAllowedFileTypes(), q.getMaxFileSizeMb(), q.getMaxFiles()))
                .toList();
        int questionCount = withQuestions
                ? questions.size()
                : (int) questionRepository.countBySurveyId(s.getId());
        return new SurveyView(s.getId(), s.getTitle(), s.getDescription(), s.getStatus().name(),
                s.getCreatorId(), s.getCreatorName(), s.getBindStudentId(),
                s.getDeadline(), s.getPublishTime(), s.getCreatedAt(),
                responseCount, questionCount, answered, s.acceptsResponses(Instant.now()), views);
    }

    static boolean isChoice(QuestionType type) {
        return Objects.equals(type, QuestionType.SINGLE_CHOICE) || Objects.equals(type, QuestionType.MULTI_CHOICE);
    }
}
