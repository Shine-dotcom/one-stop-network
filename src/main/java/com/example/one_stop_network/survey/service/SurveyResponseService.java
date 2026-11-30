package com.example.one_stop_network.survey.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import com.example.one_stop_network.survey.dto.SubmitResponseRequest;
import com.example.one_stop_network.survey.dto.SurveyFillInfoView;
import com.example.one_stop_network.survey.dto.SurveyResponseLogView;
import com.example.one_stop_network.survey.dto.SurveyResponseView;
import com.example.one_stop_network.survey.entity.Survey;
import com.example.one_stop_network.survey.entity.SurveyAnswer;
import com.example.one_stop_network.survey.entity.SurveyFile;
import com.example.one_stop_network.survey.entity.SurveyQuestion;
import com.example.one_stop_network.survey.entity.SurveyResponse;
import com.example.one_stop_network.survey.entity.SurveyResponseLog;
import com.example.one_stop_network.survey.enums.QuestionType;
import com.example.one_stop_network.survey.enums.ResponseLogAction;
import com.example.one_stop_network.survey.enums.SurveyFileStatus;
import com.example.one_stop_network.survey.enums.SurveyResponseStatus;
import com.example.one_stop_network.survey.enums.SurveyStatus;
import com.example.one_stop_network.survey.repository.SurveyAnswerRepository;
import com.example.one_stop_network.survey.repository.SurveyFileRepository;
import com.example.one_stop_network.survey.repository.SurveyQuestionRepository;
import com.example.one_stop_network.survey.repository.SurveyRepository;
import com.example.one_stop_network.survey.repository.SurveyResponseLogRepository;
import com.example.one_stop_network.survey.repository.SurveyResponseRepository;
import com.example.one_stop_network.survey.student.SurveyStudentDirectory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 答卷填报、提交与撤回。
 *
 * <p><b>一人一份，以学号为唯一身份</b>：</p>
 * <ul>
 *   <li>学号从登录态绑定的学生库档案自动带出，不接受前端传入；</li>
 *   <li>学生库未收录、被移出名单、毕业冻结的账号一律禁止填报；</li>
 *   <li>草稿可反复保存、随改随存，不校验必填；</li>
 *   <li>正式提交一次定稿，学生不能再改也不能再提交，提示「你已提交，请勿重复填报」；</li>
 *   <li>需要更正只能由管理员/问卷创建者撤回，撤回后学生可重填；</li>
 *   <li>保存草稿、提交、撤回全部写入 {@code survey_response_log}；</li>
 *   <li>判重有数据库唯一约束兜底，绕过前端直接调接口也只会有一条记录。</li>
 * </ul>
 */
@Service
public class SurveyResponseService {

    private static final int MAX_TEXT_LENGTH = 2000;
    private static final int MAX_REASON_LENGTH = 500;
    private static final String ALREADY_SUBMITTED = "你已提交，请勿重复填报";
    private static final String STUDENT_NO_TAKEN = "该学号已提交过本问卷，请勿重复填报";
    private static final String NOT_IN_ROSTER = "学号不存在或不在学生库中，不能填报";
    private static final String ACCOUNT_FROZEN = "账号已冻结，不能填报";
    private static final String DEFAULT_WITHDRAW_REASON = "管理员撤回，允许学生重新填写";

    private final SurveyRepository surveyRepository;
    private final SurveyQuestionRepository questionRepository;
    private final SurveyResponseRepository responseRepository;
    private final SurveyResponseLogRepository logRepository;
    private final SurveyAnswerRepository answerRepository;
    private final SurveyFileRepository fileRepository;
    private final SurveyStudentDirectory studentDirectory;
    private final CurrentUserResolver currentUserResolver;
    private final ObjectMapper objectMapper;

    public SurveyResponseService(SurveyRepository surveyRepository,
                                 SurveyQuestionRepository questionRepository,
                                 SurveyResponseRepository responseRepository,
                                 SurveyResponseLogRepository logRepository,
                                 SurveyAnswerRepository answerRepository,
                                 SurveyFileRepository fileRepository,
                                 SurveyStudentDirectory studentDirectory,
                                 CurrentUserResolver currentUserResolver,
                                 ObjectMapper objectMapper) {
        this.surveyRepository = surveyRepository;
        this.questionRepository = questionRepository;
        this.responseRepository = responseRepository;
        this.logRepository = logRepository;
        this.answerRepository = answerRepository;
        this.fileRepository = fileRepository;
        this.studentDirectory = studentDirectory;
        this.currentUserResolver = currentUserResolver;
        this.objectMapper = objectMapper;
    }

    // ------------------------------------------------------------------
    // 学生侧
    // ------------------------------------------------------------------

    /** 正式提交：一次定稿。已提交的答卷不能再次提交，必须由管理员撤回。 */
    @Transactional
    public Long submit(Long surveyId, SubmitResponseRequest req) {
        CurrentUser user = requireUser();
        Survey survey = requireAnswerableSurvey(surveyId);
        if (req == null) throw BizException.badRequest("缺少答卷内容");
        SurveyStudentDirectory.StudentIdentity identity = resolveIdentity(user);
        requireEligible(survey, identity);

        SurveyResponse row = prepareRow(survey, user, identity);
        List<SurveyQuestion> questions = orderedQuestions(surveyId);
        Map<Long, SubmitResponseRequest.AnswerItem> submitted = indexAnswers(questions, req.answers());
        // 提交时严格校验：必填、附件水印就绪
        List<SurveyAnswer> answers = buildAnswers(questions, submitted, user, true, true);

        persistRow(row);
        replaceAnswers(row, answers);
        row.setStatus(SurveyResponseStatus.SUBMITTED);
        row.setSubmittedAt(Instant.now());
        clearWithdrawInfo(row);
        persistRow(row);
        writeLog(ResponseLogAction.SUBMIT, row, user, null, answers.size());
        return row.getId();
    }

    /** 保存草稿：可反复覆盖，不校验必填；已提交后不能再存草稿。 */
    @Transactional
    public Long saveDraft(Long surveyId, SubmitResponseRequest req) {
        CurrentUser user = requireUser();
        Survey survey = requireAnswerableSurvey(surveyId);
        if (req == null) throw BizException.badRequest("缺少答卷内容");
        SurveyStudentDirectory.StudentIdentity identity = resolveIdentity(user);
        requireEligible(survey, identity);

        SurveyResponse row = prepareRow(survey, user, identity);
        List<SurveyQuestion> questions = orderedQuestions(surveyId);
        Map<Long, SubmitResponseRequest.AnswerItem> submitted = indexAnswers(questions, req.answers());
        // 草稿允许留空、允许附件还在生成水印
        List<SurveyAnswer> answers = buildAnswers(questions, submitted, user, false, false);

        persistRow(row);
        replaceAnswers(row, answers);
        row.setStatus(SurveyResponseStatus.DRAFT);
        row.setSubmittedAt(null);
        clearWithdrawInfo(row);
        persistRow(row);
        writeLog(ResponseLogAction.SAVE_DRAFT, row, user, null, answers.size());
        return row.getId();
    }

    /** 当前登录人对该问卷的答卷（草稿/已提交/已撤回）；未填过返回 null（接口层转为 204）。 */
    @Transactional(readOnly = true)
    public SurveyResponseView myResponse(Long surveyId) {
        CurrentUser user = requireUser();
        return responseRepository.findFirstBySurveyIdAndRespondentId(surveyId, user.id())
                .map(this::toView)
                .orElse(null);
    }

    /** 填报资格与状态：学号由登录态带出，页面据此决定能否填写、是否提示已提交。 */
    @Transactional(readOnly = true)
    public SurveyFillInfoView fillInfo(Long surveyId) {
        CurrentUser user = requireUser();
        Survey survey = surveyRepository.findById(surveyId)
                .orElseThrow(() -> BizException.notFound("问卷"));
        SurveyResponse row = responseRepository.findFirstBySurveyIdAndRespondentId(surveyId, user.id())
                .orElse(null);
        SurveyStudentDirectory.StudentIdentity identity = resolveIdentity(user);
        boolean bound = Boolean.TRUE.equals(survey.getBindStudentId());
        SurveyResponseStatus status = row == null ? null : statusOf(row);

        String message = null;
        if (identity != null && identity.frozen()) {
            message = ACCOUNT_FROZEN;
        } else if (bound && identity == null) {
            message = NOT_IN_ROSTER;
        } else if (status == SurveyResponseStatus.SUBMITTED) {
            message = ALREADY_SUBMITTED;
        } else if (!isOpen(survey)) {
            message = survey.getStatus() != SurveyStatus.PUBLISHED ? "问卷未发布或已关闭" : "问卷已过截止时间";
        }

        boolean canWrite = message == null;
        return new SurveyFillInfoView(
                row == null ? null : row.getId(),
                identity == null ? null : identity.studentNumber(),
                identity == null ? null : identity.className(),
                identity != null,
                identity != null && identity.frozen(),
                bound,
                status == null ? null : status.name(),
                status == null ? null : status.getLabel(),
                canWrite,
                canWrite,
                message);
    }

    // ------------------------------------------------------------------
    // 管理侧
    // ------------------------------------------------------------------

    /** 创建者 / 管理员查看该问卷的全部答卷（按提交时间倒序）。 */
    @Transactional(readOnly = true)
    public List<SurveyResponseView> listResponses(Long surveyId) {
        Survey survey = surveyRepository.findById(surveyId)
                .orElseThrow(() -> BizException.notFound("问卷"));
        CurrentUser user = requireUser();
        requireManager(user, survey, "答卷仅问卷创建者与管理员可查看");
        return responseRepository.findBySurveyIdOrderByIdDesc(surveyId).stream()
                .map(this::toView)
                .toList();
    }

    /** 答卷操作日志（草稿保存、提交、撤回），仅创建者与管理员可看。 */
    @Transactional(readOnly = true)
    public List<SurveyResponseLogView> listLogs(Long surveyId) {
        Survey survey = surveyRepository.findById(surveyId)
                .orElseThrow(() -> BizException.notFound("问卷"));
        CurrentUser user = requireUser();
        requireManager(user, survey, "答卷日志仅问卷创建者与管理员可查看");
        return logRepository.findBySurveyIdOrderByCreatedAtAscIdAsc(surveyId).stream()
                .map(this::toLogView)
                .toList();
    }

    /**
     * 管理员撤回已提交的答卷，学生方可重填；撤回本身与之后的重新提交都记日志。
     */
    @Transactional
    public SurveyResponseView withdraw(Long surveyId, Long responseId, String reason) {
        Survey survey = surveyRepository.findById(surveyId)
                .orElseThrow(() -> BizException.notFound("问卷"));
        CurrentUser user = requireUser();
        requireManager(user, survey, "答卷仅问卷创建者与管理员可撤回");

        SurveyResponse row = responseRepository.findById(responseId)
                .orElseThrow(() -> BizException.notFound("答卷"));
        if (!Objects.equals(row.getSurveyId(), surveyId)) {
            throw BizException.notFound("答卷");
        }
        SurveyResponseStatus status = statusOf(row);
        if (status == SurveyResponseStatus.WITHDRAWN) {
            throw BizException.conflict("该答卷已撤回，学生可重新填写");
        }
        if (status != SurveyResponseStatus.SUBMITTED) {
            throw BizException.conflict("仅已提交的答卷可以撤回，当前状态：" + status.getLabel());
        }
        String note = normalize(reason);
        if (note == null) note = DEFAULT_WITHDRAW_REASON;
        if (note.length() > MAX_REASON_LENGTH) {
            throw BizException.badRequest("撤回原因不能超过 " + MAX_REASON_LENGTH + " 字");
        }

        row.setStatus(SurveyResponseStatus.WITHDRAWN);
        row.setWithdrawnAt(Instant.now());
        row.setWithdrawnBy(user.account());
        row.setWithdrawReason(note);
        persistRow(row);
        answerRepository.deleteByResponseIdIn(List.of(row.getId()));
        writeLog(ResponseLogAction.WITHDRAW, row, user, note, 0);
        return toView(row);
    }

    /** 问卷物理删除时同步清除答卷、答案与日志。 */
    @Transactional
    public void deleteBySurvey(Long surveyId) {
        List<Long> responseIds = responseRepository.findBySurveyIdOrderByIdDesc(surveyId)
                .stream().map(SurveyResponse::getId).toList();
        if (!responseIds.isEmpty()) {
            answerRepository.deleteByResponseIdIn(responseIds);
        }
        responseRepository.deleteBySurveyId(surveyId);
        logRepository.deleteBySurveyId(surveyId);
    }

    // ------------------------------------------------------------------
    // 内部：资格与判重
    // ------------------------------------------------------------------

    private Survey requireAnswerableSurvey(Long surveyId) {
        Survey survey = surveyRepository.findById(surveyId)
                .orElseThrow(() -> BizException.notFound("问卷"));
        // 截止判定以服务端收到请求的时刻为准：到达截止时刻即视为已截止，不依赖前端是否停留。
        if (survey.isDeadlineReached(Instant.now())) {
            throw BizException.badRequest("问卷已截止，答卷停止接收");
        }
        if (survey.getStatus() != SurveyStatus.PUBLISHED) {
            throw BizException.badRequest(survey.getStatus() == SurveyStatus.CLOSED
                    ? "问卷已关闭，答卷停止接收" : "问卷未发布，暂不接收答卷");
        }
        return survey;
    }

    private boolean isOpen(Survey survey) {
        return survey.acceptsResponses(Instant.now());
    }

    /**
     * 登录态解析学号：以学生库为准。被移出名单的账号等价于不在学生库中。
     */
    private SurveyStudentDirectory.StudentIdentity resolveIdentity(CurrentUser user) {
        Optional<SurveyStudentDirectory.StudentIdentity> identity = studentDirectory.findByUserId(user.id());
        return identity.filter(SurveyStudentDirectory.StudentIdentity::rosterActive).orElse(null);
    }

    private void requireEligible(Survey survey, SurveyStudentDirectory.StudentIdentity identity) {
        if (identity != null && identity.frozen()) throw BizException.forbidden(ACCOUNT_FROZEN);
        if (Boolean.TRUE.equals(survey.getBindStudentId()) && identity == null) {
            throw BizException.badRequest(NOT_IN_ROSTER);
        }
    }

    /**
     * 取本次提交对应的答卷行：首次填报新建，草稿/已撤回复用同一行。
     * 已提交的答卷直接拦截，不产生第二条记录。
     */
    private SurveyResponse prepareRow(Survey survey, CurrentUser user,
                                      SurveyStudentDirectory.StudentIdentity identity) {
        boolean bound = Boolean.TRUE.equals(survey.getBindStudentId());
        SurveyResponse row = responseRepository
                .findFirstBySurveyIdAndRespondentId(survey.getId(), user.id())
                .orElse(null);
        if (row != null && statusOf(row) == SurveyResponseStatus.SUBMITTED) {
            throw BizException.conflict(ALREADY_SUBMITTED);
        }
        if (row == null) {
            row = new SurveyResponse();
            row.setSurveyId(survey.getId());
            row.setRespondentId(user.id());
            row.setStatus(SurveyResponseStatus.DRAFT);
        }
        row.setRespondentName(user.name());
        if (bound) {
            // 学号是唯一身份：同一学号换个账号也不能再占一份
            Optional<SurveyResponse> clash = responseRepository
                    .findBySurveyIdAndStudentNo(survey.getId(), identity.studentNumber());
            if (clash.isPresent() && !Objects.equals(clash.get().getId(), row.getId())) {
                throw BizException.conflict(STUDENT_NO_TAKEN);
            }
            row.setStudentNo(identity.studentNumber());
        } else {
            row.setStudentNo(null);
        }
        return row;
    }

    private void persistRow(SurveyResponse row) {
        try {
            responseRepository.saveAndFlush(row);
        } catch (DataIntegrityViolationException ex) {
            // 并发提交时由唯一约束兜底，同样提示已提交而不是产生第二条记录
            throw BizException.conflict(ALREADY_SUBMITTED);
        }
    }

    private void replaceAnswers(SurveyResponse row, List<SurveyAnswer> answers) {
        answerRepository.deleteByResponseIdIn(List.of(row.getId()));
        for (SurveyAnswer answer : answers) {
            answer.setResponseId(row.getId());
        }
        if (!answers.isEmpty()) {
            answerRepository.saveAll(answers);
        }
    }

    private void clearWithdrawInfo(SurveyResponse row) {
        row.setWithdrawnAt(null);
        row.setWithdrawnBy(null);
        row.setWithdrawReason(null);
    }

    private SurveyResponseStatus statusOf(SurveyResponse row) {
        return row.getStatus() == null ? SurveyResponseStatus.SUBMITTED : row.getStatus();
    }

    // ------------------------------------------------------------------
    // 内部：题目作答校验
    // ------------------------------------------------------------------

    private List<SurveyQuestion> orderedQuestions(Long surveyId) {
        List<SurveyQuestion> questions = questionRepository.findBySurveyIdOrderBySortOrderAsc(surveyId);
        if (questions.isEmpty()) throw BizException.badRequest("问卷暂无题目");
        return questions;
    }

    private Map<Long, SubmitResponseRequest.AnswerItem> indexAnswers(
            List<SurveyQuestion> questions, List<SubmitResponseRequest.AnswerItem> items) {
        Map<Long, SubmitResponseRequest.AnswerItem> submitted = new LinkedHashMap<>();
        if (items != null) {
            for (SubmitResponseRequest.AnswerItem item : items) {
                if (item == null || item.questionId() == null) {
                    throw BizException.badRequest("答卷题目信息不完整");
                }
                if (submitted.putIfAbsent(item.questionId(), item) != null) {
                    throw BizException.badRequest("同一题目重复作答");
                }
            }
        }
        Set<Long> known = questions.stream().map(SurveyQuestion::getId).collect(Collectors.toSet());
        for (Long questionId : submitted.keySet()) {
            if (!known.contains(questionId)) {
                throw BizException.badRequest("答卷包含不属于该问卷的题目");
            }
        }
        return submitted;
    }

    private List<SurveyAnswer> buildAnswers(List<SurveyQuestion> questions,
                                            Map<Long, SubmitResponseRequest.AnswerItem> submitted,
                                            CurrentUser user,
                                            boolean enforceRequired,
                                            boolean requireFilesReady) {
        List<SurveyAnswer> answers = new ArrayList<>();
        for (SurveyQuestion question : questions) {
            SubmitResponseRequest.AnswerItem item = submitted.get(question.getId());
            SurveyAnswer answer = buildAnswer(question, item, user, requireFilesReady);
            if (answer == null) {
                if (enforceRequired && Boolean.TRUE.equals(question.getRequired())) {
                    throw BizException.badRequest("《" + question.getTitle() + "》为必填项");
                }
                continue;
            }
            answers.add(answer);
        }
        return answers;
    }

    private SurveyAnswer buildAnswer(SurveyQuestion question, SubmitResponseRequest.AnswerItem item,
                                     CurrentUser user, boolean requireFilesReady) {
        QuestionType type = question.getType();
        if (item == null) return null;

        switch (type) {
            case SINGLE_CHOICE -> {
                if (item.optionIndex() == null) return null;
                List<String> options = SurveyService.parseOptions(question.getOptions(), objectMapper);
                if (item.optionIndex() < 0 || item.optionIndex() >= options.size()) {
                    throw BizException.badRequest("《" + question.getTitle() + "》选项不合法");
                }
                SurveyAnswer answer = new SurveyAnswer();
                answer.setQuestionId(question.getId());
                answer.setOptionIndex(item.optionIndex());
                return answer;
            }
            case MULTI_CHOICE -> {
                if (item.optionIndexes() == null || item.optionIndexes().isEmpty()) return null;
                List<String> options = SurveyService.parseOptions(question.getOptions(), objectMapper);
                Set<Integer> indexes = new LinkedHashSet<>(item.optionIndexes());
                if (indexes.size() != item.optionIndexes().size()) {
                    throw BizException.badRequest("《" + question.getTitle() + "》选项重复");
                }
                for (Integer index : indexes) {
                    if (index == null || index < 0 || index >= options.size()) {
                        throw BizException.badRequest("《" + question.getTitle() + "》选项不合法");
                    }
                }
                SurveyAnswer answer = new SurveyAnswer();
                answer.setQuestionId(question.getId());
                answer.setOptionIndexes(writeJson(new ArrayList<>(indexes)));
                return answer;
            }
            case TEXT -> {
                if (item.textContent() == null || item.textContent().isBlank()) return null;
                String text = item.textContent().trim();
                if (text.length() > MAX_TEXT_LENGTH) {
                    throw BizException.badRequest("《" + question.getTitle() + "》填写内容不能超过 "
                            + MAX_TEXT_LENGTH + " 个字符");
                }
                SurveyAnswer answer = new SurveyAnswer();
                answer.setQuestionId(question.getId());
                answer.setTextContent(text);
                return answer;
            }
            case SCORE -> {
                if (item.scoreValue() == null) return null;
                int min = question.getScoreMin() == null ? 1 : question.getScoreMin();
                int max = question.getScoreMax() == null ? 5 : question.getScoreMax();
                if (item.scoreValue() < min || item.scoreValue() > max) {
                    throw BizException.badRequest("《" + question.getTitle() + "》打分应在 " + min + "~" + max + " 之间");
                }
                SurveyAnswer answer = new SurveyAnswer();
                answer.setQuestionId(question.getId());
                answer.setScoreValue(item.scoreValue());
                return answer;
            }
            case FILE -> {
                if (item.fileIds() == null || item.fileIds().isEmpty()) return null;
                List<Long> fileIds = item.fileIds().stream().filter(Objects::nonNull).distinct().toList();
                if (fileIds.isEmpty()) return null;
                int maxFiles = question.getMaxFiles() == null ? 1 : question.getMaxFiles();
                if (fileIds.size() > maxFiles) {
                    throw BizException.badRequest("《" + question.getTitle() + "》最多上传 " + maxFiles + " 份附件");
                }
                for (Long fileId : fileIds) {
                    SurveyFile file = fileRepository.findById(fileId)
                            .orElseThrow(() -> BizException.badRequest("附件不存在或已失效"));
                    if (!file.getSurveyId().equals(question.getSurvey().getId())) {
                        throw BizException.badRequest("附件不属于当前问卷");
                    }
                    if (!file.getQuestionId().equals(question.getId())) {
                        throw BizException.badRequest("附件与题目不匹配");
                    }
                    if (!file.getUploaderId().equals(user.id())) {
                        throw BizException.forbidden("只能使用本人上传的附件");
                    }
                    if (file.getStatus() == SurveyFileStatus.FAILED) {
                        throw BizException.badRequest("《" + question.getTitle() + "》附件"
                                + (file.getFailureReason() == null ? "处理失败，请重新上传" : "：" + file.getFailureReason()));
                    }
                    if (requireFilesReady && file.getStatus() != SurveyFileStatus.READY) {
                        throw BizException.conflict("附件水印正在生成，请稍后提交");
                    }
                }
                SurveyAnswer answer = new SurveyAnswer();
                answer.setQuestionId(question.getId());
                answer.setFileIds(writeJson(fileIds));
                return answer;
            }
            default -> throw BizException.badRequest("不支持的题型");
        }
    }

    // ------------------------------------------------------------------
    // 内部：视图与日志
    // ------------------------------------------------------------------

    private void writeLog(ResponseLogAction action, SurveyResponse row, CurrentUser actor,
                          String reason, int answerCount) {
        SurveyResponseLog log = new SurveyResponseLog();
        log.setSurveyId(row.getSurveyId());
        log.setResponseId(row.getId());
        log.setStudentNo(row.getStudentNo());
        log.setRespondentId(row.getRespondentId());
        log.setRespondentName(row.getRespondentName());
        log.setAction(action);
        log.setActorId(actor.id());
        log.setActorAccount(actor.account());
        log.setActorName(actor.name());
        log.setActorRole(roleOf(actor));
        log.setReason(reason);
        log.setAnswerCount(answerCount);
        logRepository.save(log);
    }

    private String roleOf(CurrentUser user) {
        if (user.authorities() == null) return null;
        for (RoleType role : RoleType.values()) {
            if (user.hasRole(role)) return role.name();
        }
        return null;
    }

    private SurveyResponseView toView(SurveyResponse response) {
        List<SurveyQuestion> questions = questionRepository.findBySurveyIdOrderBySortOrderAsc(response.getSurveyId());
        Map<Long, SurveyQuestion> byId = questions.stream()
                .collect(Collectors.toMap(SurveyQuestion::getId, Function.identity()));
        List<SurveyAnswer> answers = answerRepository.findByResponseId(response.getId());

        List<SurveyResponseView.AnswerView> views = new ArrayList<>();
        for (SurveyAnswer answer : answers) {
            SurveyQuestion question = byId.get(answer.getQuestionId());
            List<String> options = question == null ? List.of()
                    : SurveyService.parseOptions(question.getOptions(), objectMapper);
            String optionText = answer.getOptionIndex() != null && answer.getOptionIndex() >= 0
                    && answer.getOptionIndex() < options.size()
                    ? options.get(answer.getOptionIndex()) : null;
            List<Integer> optionIndexes = readInts(answer.getOptionIndexes());
            List<String> optionTexts = new ArrayList<>();
            for (Integer index : optionIndexes) {
                if (index != null && index >= 0 && index < options.size()) {
                    optionTexts.add(options.get(index));
                }
            }
            List<Long> fileIds = readLongs(answer.getFileIds());
            List<SurveyResponseView.FileView> files = fileIds.isEmpty() ? List.of()
                    : fileRepository.findByIdInAndSurveyId(fileIds, response.getSurveyId()).stream()
                    .map(f -> new SurveyResponseView.FileView(f.getId(), f.getFilename(), f.getContentType(),
                            f.getSize() == null ? 0 : f.getSize(),
                            f.getStatus() == null ? null : f.getStatus().name()))
                    .toList();
            views.add(new SurveyResponseView.AnswerView(
                    answer.getQuestionId(),
                    question == null ? "（题目已删除）" : question.getTitle(),
                    question == null ? null : question.getType().name(),
                    answer.getOptionIndex(), optionIndexes,
                    optionText, optionTexts, answer.getTextContent(), answer.getScoreValue(), files));
        }
        SurveyResponseStatus status = statusOf(response);
        return new SurveyResponseView(response.getId(), response.getSurveyId(),
                response.getRespondentName(), response.getStudentNo(),
                status.name(), status.getLabel(),
                response.getSubmittedAt(), response.getUpdatedAt(),
                response.getWithdrawnAt(), response.getWithdrawnBy(), response.getWithdrawReason(), views);
    }

    private SurveyResponseLogView toLogView(SurveyResponseLog log) {
        return new SurveyResponseLogView(log.getId(), log.getResponseId(), log.getStudentNo(),
                log.getRespondentName(),
                log.getAction() == null ? null : log.getAction().name(),
                log.getAction() == null ? null : log.getAction().getLabel(),
                log.getActorName(), log.getActorAccount(), log.getActorRole(),
                log.getReason(), log.getAnswerCount(), log.getCreatedAt());
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw BizException.badRequest("答案序列化失败");
        }
    }

    private List<Integer> readInts(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            Integer[] values = objectMapper.readValue(json, Integer[].class);
            return values == null ? List.of() : Arrays.asList(values);
        } catch (Exception ex) {
            return List.of();
        }
    }

    private List<Long> readLongs(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            Long[] values = objectMapper.readValue(json, Long[].class);
            return values == null ? List.of() : Arrays.asList(values);
        } catch (Exception ex) {
            return List.of();
        }
    }

    private CurrentUser requireUser() {
        return currentUserResolver.requireCurrentUser();
    }

    private void requireManager(CurrentUser user, Survey survey, String what) {
        if (!isAdmin(user) && !Objects.equals(survey.getCreatorId(), user.id())) {
            throw BizException.forbidden(what);
        }
    }

    private static String normalize(String value) {
        if (value == null) return null;
        String text = value.strip();
        return text.isEmpty() ? null : text;
    }

    private boolean isAdmin(CurrentUser user) {
        return user.hasRole(RoleType.ADMIN) || user.hasRole(RoleType.SUPER_ADMIN);
    }
}
