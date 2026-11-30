package com.example.one_stop_network.survey.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import com.example.one_stop_network.survey.dto.SurveyRequest;
import com.example.one_stop_network.survey.dto.SurveyView;
import com.example.one_stop_network.survey.entity.Survey;
import com.example.one_stop_network.survey.enums.SurveyStatus;
import com.example.one_stop_network.survey.repository.SurveyQuestionRepository;
import com.example.one_stop_network.survey.repository.SurveyRepository;
import com.example.one_stop_network.survey.repository.SurveyResponseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * 问卷创建与编辑（模块三 5.1 大框架）。
 *
 * 职责：
 * - CRUD：创建、编辑（整体保存题目，含拖拽后的顺序）、删除；
 * - 可见性：仅创建者与管理员可见（requireVisible）；
 * - 发布校验：发布前自动校验必填项（validateForPublish）；
 * - 删除：物理删除，答卷同步清除（SurveyResponseService.deleteBySurvey）。
 *
 * TODO（细分实现）：
 * - 题目选项 JSON 序列化、编辑锁定策略、问卷预览数据组装；
 * - 删除时上传文件清理。
 */
@Service
public class SurveyService {

    private final SurveyRepository surveyRepository;
    private final SurveyQuestionRepository questionRepository;
    private final SurveyResponseRepository responseRepository;
    private final CurrentUserResolver currentUserResolver;

    public SurveyService(SurveyRepository surveyRepository,
                         SurveyQuestionRepository questionRepository,
                         SurveyResponseRepository responseRepository,
                         CurrentUserResolver currentUserResolver) {
        this.surveyRepository = surveyRepository;
        this.questionRepository = questionRepository;
        this.responseRepository = responseRepository;
        this.currentUserResolver = currentUserResolver;
    }

    /** 列表：管理员看全部，其他人只看自己创建的 */
    @Transactional(readOnly = true)
    public List<SurveyView> list() {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        List<Survey> surveys = isAdmin(user)
                ? surveyRepository.findAllByOrderByIdDesc()
                : surveyRepository.findByCreatorIdOrderByIdDesc(user.id());
        return surveys.stream().map(s -> toView(s, 0L, List.of())).toList();
    }

    /** 详情：仅创建者与管理员可见 */
    @Transactional(readOnly = true)
    public SurveyView get(Long id) {
        Survey survey = requireVisible(id);
        long count = responseRepository.countBySurveyId(id);
        return toView(survey, count, List.of()); // TODO：组装题目列表与预览数据
    }

    @Transactional
    public SurveyView create(SurveyRequest req) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        Survey survey = new Survey();
        survey.setTitle(req.title());
        survey.setDescription(req.description());
        survey.setBindStudentId(Boolean.TRUE.equals(req.bindStudentId()));
        survey.setDeadline(parseDeadline(req.deadline()));
        survey.setCreatorId(user.id());
        survey.setCreatorName(user.name());
        survey.setStatus(SurveyStatus.DRAFT);
        surveyRepository.save(survey);
        saveQuestions(survey, req);
        return toView(survey, 0L, List.of());
    }

    @Transactional
    public SurveyView update(Long id, SurveyRequest req) {
        Survey survey = requireVisible(id);
        if (survey.getStatus() != SurveyStatus.DRAFT) {
            throw BizException.badRequest("仅草稿问卷可编辑");
        }
        survey.setTitle(req.title());
        survey.setDescription(req.description());
        survey.setBindStudentId(Boolean.TRUE.equals(req.bindStudentId()));
        survey.setDeadline(parseDeadline(req.deadline()));
        questionRepository.deleteBySurveyId(id); // 整体替换题目，实现拖拽排序
        saveQuestions(survey, req);
        return toView(survey, 0L, List.of());
    }

    /** 发布：发布前自动校验必填项 */
    @Transactional
    public void publish(Long id) {
        Survey survey = requireVisible(id);
        validateForPublish(survey);
        survey.setStatus(SurveyStatus.PUBLISHED);
        survey.setPublishTime(Instant.now());
    }

    /** 物理删除，答卷同步清除 */
    @Transactional
    public void delete(Long id) {
        Survey survey = requireVisible(id);
        questionRepository.deleteBySurveyId(id);
        responseRepository.deleteBySurveyId(id); // TODO：级联删除 SurveyAnswer 与上传文件
        surveyRepository.delete(survey);
    }

    /** 定时任务用：已到截止时间、仍处于发布状态的问卷 ID 列表 */
    @Transactional(readOnly = true)
    public List<Long> listExpiredSurveyIds() {
        return surveyRepository.findByStatusAndDeadlineBefore(SurveyStatus.PUBLISHED, Instant.now())
                .stream().map(Survey::getId).toList();
    }

    /** 定时任务用：单个问卷到截止时间自动关闭 */
    @Transactional
    public void autoCloseOne(Long id) {
        surveyRepository.findById(id).ifPresent(s -> s.setStatus(SurveyStatus.CLOSED));
    }

    /** 发布前校验：TODO 细分规则（题目非空、必填题型完整、选项/分值范围等） */
    private void validateForPublish(Survey survey) {
        // TODO：题目列表为空 → 拒绝发布；单选/多选无选项 → 拒绝；打分题 min<max 校验等
    }

    private void saveQuestions(Survey survey, SurveyRequest req) {
        // TODO：按 req.questions() 顺序持久化 SurveyQuestion（含 options JSON 序列化）
    }

    private Instant parseDeadline(String deadline) {
        return deadline == null || deadline.isBlank() ? null : Instant.parse(deadline);
    }

    private Survey requireVisible(Long id) {
        Survey survey = surveyRepository.findById(id)
                .orElseThrow(() -> BizException.notFound("问卷不存在"));
        CurrentUser user = currentUserResolver.requireCurrentUser();
        boolean admin = isAdmin(user);
        if (!admin && !survey.getCreatorId().equals(user.id())) {
            throw BizException.forbidden("问卷仅创建者与管理员可见");
        }
        return survey;
    }

    private boolean isAdmin(CurrentUser user) {
        return user.hasRole(RoleType.ADMIN) || user.hasRole(RoleType.SUPER_ADMIN);
    }

    private SurveyView toView(Survey s, Long responseCount, List<SurveyView.QuestionView> questions) {
        return new SurveyView(s.getId(), s.getTitle(), s.getDescription(), s.getStatus().name(),
                s.getCreatorId(), s.getCreatorName(), s.getBindStudentId(),
                s.getDeadline(), s.getPublishTime(), s.getCreatedAt(), responseCount, questions);
    }
}
