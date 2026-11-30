package com.example.one_stop_network.survey.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.AuditEntry;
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
import com.example.one_stop_network.survey.entity.Survey;
import com.example.one_stop_network.survey.entity.SurveyQuestion;
import com.example.one_stop_network.survey.enums.QuestionType;
import com.example.one_stop_network.survey.enums.SurveyStatus;
import com.example.one_stop_network.survey.repository.SurveyAnswerRepository;
import com.example.one_stop_network.survey.repository.SurveyFileRepository;
import com.example.one_stop_network.survey.repository.SurveyQuestionRepository;
import com.example.one_stop_network.survey.repository.SurveyRepository;
import com.example.one_stop_network.survey.repository.SurveyResponseRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SurveyServiceTest {

    private final SurveyRepository surveys = mock(SurveyRepository.class);
    private final SurveyQuestionRepository questions = mock(SurveyQuestionRepository.class);
    private final SurveyResponseRepository responses = mock(SurveyResponseRepository.class);
    private final SurveyAnswerRepository answers = mock(SurveyAnswerRepository.class);
    private final SurveyFileRepository files = mock(SurveyFileRepository.class);
    private final CurrentUserResolver currentUser = mock(CurrentUserResolver.class);
    private final EvaluationAuditService auditLog = mock(EvaluationAuditService.class);
    private final SurveyService service = new SurveyService(surveys, questions, responses, answers, files,
            currentUser, JsonMapper.builder().build(), auditLog);

    private final CurrentUser teacher = new CurrentUser(7L, "t001", "王老师", Set.of(RoleType.TEACHER.authority()));

    {
        when(currentUser.requireCurrentUser()).thenReturn(teacher);
    }

    private static SurveyRequest.QuestionItem choice(Long id, QuestionType type, String title, List<String> options) {
        return new SurveyRequest.QuestionItem(id, type, title, null, true, null, options,
                null, null, null, null, null, null);
    }

    private static Survey draft(Long id) {
        Survey survey = new Survey();
        survey.setTitle("调查");
        survey.setCreatorId(7L);
        survey.setCreatorName("王老师");
        survey.setStatus(SurveyStatus.DRAFT);
        ReflectionTestUtils.setField(survey, "id", id);
        return survey;
    }

    @Test
    void createPersistsQuestionsInSubmittedOrderWithNormalizedSortOrder() {
        SurveyRequest request = new SurveyRequest("校园问卷", null, false, null, List.of(
                choice(null, QuestionType.SINGLE_CHOICE, "第一题", List.of("A", "B")),
                choice(null, QuestionType.TEXT, "第二题", null)));

        service.create(request);

        ArgumentCaptor<SurveyQuestion> saved = ArgumentCaptor.forClass(SurveyQuestion.class);
        verify(questions, times(2)).save(saved.capture());
        assertEquals(List.of(1, 2), saved.getAllValues().stream().map(SurveyQuestion::getSortOrder).toList());
        assertEquals(List.of("第一题", "第二题"),
                saved.getAllValues().stream().map(SurveyQuestion::getTitle).toList());
        assertEquals("[\"A\",\"B\"]", saved.getAllValues().get(0).getOptions());
    }

    @Test
    void createRejectsBlankSurveyTitle() {
        assertThrows(BizException.class, () -> service.create(new SurveyRequest(" ", null, false, null, List.of())));
        verify(surveys, never()).save(any());
    }

    @Test
    void updatingExistingQuestionKeepsItsIdAndRejectsTypeConversion() {
        Survey survey = draft(11L);
        SurveyQuestion existing = new SurveyQuestion();
        existing.setSurvey(survey);
        existing.setType(QuestionType.SINGLE_CHOICE);
        existing.setTitle("旧题");
        existing.setSortOrder(1);
        ReflectionTestUtils.setField(existing, "id", 101L);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(existing));

        SurveyRequest.QuestionItem converted = new SurveyRequest.QuestionItem(existing.getId(),
                QuestionType.MULTI_CHOICE, "改成多选", 1, false, null, List.of("A", "B"),
                null, null, null, null, null, null);
        assertThrows(BizException.class,
                () -> service.update(11L, new SurveyRequest("调查", null, false, null, List.of(converted))));
        assertFalse(existing.getType() == QuestionType.MULTI_CHOICE);
    }

    @Test
    void reorderRejectsIncompleteIdList() {
        Survey survey = draft(11L);
        SurveyQuestion first = new SurveyQuestion();
        first.setSurvey(survey);
        first.setType(QuestionType.TEXT);
        first.setTitle("一");
        first.setSortOrder(1);
        ReflectionTestUtils.setField(first, "id", 101L);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(first));

        assertThrows(BizException.class, () -> service.reorder(11L, new ReorderRequest(List.of())));
        assertThrows(BizException.class, () -> service.reorder(11L, new ReorderRequest(List.of(999L))));
        verify(questions, never()).save(any());
    }

    @Test
    void reorderRewritesSortOrderForPublishedSurveys() {
        Survey survey = draft(11L);
        survey.setStatus(SurveyStatus.PUBLISHED);
        SurveyQuestion first = new SurveyQuestion();
        first.setSurvey(survey);
        first.setType(QuestionType.TEXT);
        first.setTitle("一");
        first.setSortOrder(1);
        ReflectionTestUtils.setField(first, "id", 101L);
        SurveyQuestion second = new SurveyQuestion();
        second.setSurvey(survey);
        second.setType(QuestionType.TEXT);
        second.setTitle("二");
        second.setSortOrder(2);
        ReflectionTestUtils.setField(second, "id", 102L);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(first, second));

        service.reorder(11L, new ReorderRequest(List.of(102L, 101L)));

        assertEquals(2, first.getSortOrder());
        assertEquals(1, second.getSortOrder());
    }

    @Test
    void publishRequiresAtLeastOneQuestion() {
        Survey survey = draft(11L);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of());

        assertThrows(BizException.class, () -> service.publish(11L));
        assertEquals(SurveyStatus.DRAFT, survey.getStatus());
    }

    @Test
    void publishRejectsChoiceQuestionWithTooFewOptions() {
        Survey survey = draft(11L);
        SurveyQuestion question = new SurveyQuestion();
        question.setSurvey(survey);
        question.setType(QuestionType.SINGLE_CHOICE);
        question.setTitle("单选题");
        question.setOptions("[\"只有一个\"]");
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(question));

        assertThrows(BizException.class, () -> service.publish(11L));
    }

    @Test
    void publishAcceptsWellFormedSurvey() {
        Survey survey = draft(11L);
        SurveyQuestion question = new SurveyQuestion();
        question.setSurvey(survey);
        question.setType(QuestionType.SCORE);
        question.setTitle("满意度");
        question.setScoreMin(1);
        question.setScoreMax(5);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(question));

        service.publish(11L);

        assertEquals(SurveyStatus.PUBLISHED, survey.getStatus());
        assertNotNull(survey.getPublishTime());
    }

    @Test
    void validateAggregatesAllIssuesInsteadOfStoppingAtFirst() {
        Survey survey = draft(11L);
        SurveyQuestion blankTitle = new SurveyQuestion();
        blankTitle.setSurvey(survey);
        blankTitle.setType(QuestionType.TEXT);
        blankTitle.setTitle(" ");
        blankTitle.setSortOrder(1);
        SurveyQuestion tooFewOptions = new SurveyQuestion();
        tooFewOptions.setSurvey(survey);
        tooFewOptions.setType(QuestionType.MULTI_CHOICE);
        tooFewOptions.setTitle("多选题");
        tooFewOptions.setOptions("[\"\"]");
        tooFewOptions.setRequired(true);
        tooFewOptions.setSortOrder(2);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(blankTitle, tooFewOptions));

        SurveyValidationView result = service.validate(11L);

        assertFalse(result.valid());
        assertEquals(List.of(1, 2, 2, 2), result.issues().stream().map(SurveyValidationView.Issue::sortOrder).toList());
        assertTrue(result.issues().stream().anyMatch(i -> "缺少题目标题".equals(i.message())));
        assertTrue(result.issues().stream().anyMatch(i -> "存在空白选项，请补全或删除".equals(i.message())));
        // 必填题未写说明只提醒、不阻断
        assertEquals(1, result.issues().stream()
                .filter(i -> SurveyValidationView.LEVEL_WARN.equals(i.level())).count());
    }

    @Test
    void validateAllowsOptionalQuestionWithoutDescriptionAndAnyScoring() {
        Survey survey = draft(11L);
        SurveyQuestion optionalText = new SurveyQuestion();
        optionalText.setSurvey(survey);
        optionalText.setType(QuestionType.TEXT);
        optionalText.setTitle("补充意见");
        optionalText.setRequired(false);
        optionalText.setSortOrder(1);
        SurveyQuestion requiredWithDesc = new SurveyQuestion();
        requiredWithDesc.setSurvey(survey);
        requiredWithDesc.setType(QuestionType.SCORE);
        requiredWithDesc.setTitle("满意度");
        requiredWithDesc.setDescription("1 分最低，5 分最高");
        requiredWithDesc.setRequired(true);
        requiredWithDesc.setScoreMin(1);
        requiredWithDesc.setScoreMax(5);
        requiredWithDesc.setSortOrder(2);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(optionalText, requiredWithDesc));

        SurveyValidationView result = service.validate(11L);

        assertTrue(result.valid());
        assertTrue(result.issues().isEmpty());
    }

    @Test
    void publishReportsAllBlockingIssuesInOneMessage() {
        Survey survey = draft(11L);
        SurveyQuestion noTitle = new SurveyQuestion();
        noTitle.setSurvey(survey);
        noTitle.setType(QuestionType.TEXT);
        noTitle.setTitle("");
        noTitle.setSortOrder(1);
        SurveyQuestion noOptions = new SurveyQuestion();
        noOptions.setSurvey(survey);
        noOptions.setType(QuestionType.SINGLE_CHOICE);
        noOptions.setTitle("单选题");
        noOptions.setOptions("[\"只有一个\"]");
        noOptions.setSortOrder(2);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(noTitle, noOptions));

        BizException ex = assertThrows(BizException.class, () -> service.publish(11L));

        assertTrue(ex.getMessage().contains("第 1 题"));
        assertTrue(ex.getMessage().contains("第 2 题"));
        assertEquals(SurveyStatus.DRAFT, survey.getStatus());
    }

    @Test
    void updatingPublishedSurveyIsRejected() {
        Survey survey = draft(11L);
        survey.setStatus(SurveyStatus.PUBLISHED);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));

        assertThrows(BizException.class,
                () -> service.update(11L, new SurveyRequest("调查", null, false, null, List.of())));
        verify(questions, never()).deleteBySurveyId(anyLong());
    }

    @Test
    void nonOwnerCannotEdit() {
        Survey survey = draft(11L);
        survey.setCreatorId(99L);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        assertThrows(BizException.class,
                () -> service.update(11L, new SurveyRequest("调查", null, false, null, List.of())));
    }

    @Test
    void publishRejectsSurveyWhoseDeadlineAlreadyPassed() {
        Survey survey = draft(11L);
        survey.setDeadline(Instant.now().minusSeconds(60));
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));

        BizException error = assertThrows(BizException.class, () -> service.publish(11L));

        assertTrue(error.getMessage().contains("截止时间已过"));
        assertEquals(SurveyStatus.DRAFT, survey.getStatus());
    }

    @Test
    void extendDeadlineReopensClosedSurveyAndWritesAudit() {
        Survey survey = draft(11L);
        survey.setStatus(SurveyStatus.CLOSED);
        survey.setDeadline(Instant.now().minusSeconds(60));
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of());

        Instant newDeadline = Instant.now().plusSeconds(3600);
        service.extendDeadline(11L, new SurveyDeadlineRequest(newDeadline.toString(), "学生反映打不开"));

        assertEquals(SurveyStatus.PUBLISHED, survey.getStatus());
        assertEquals(newDeadline, survey.getDeadline());
        ArgumentCaptor<AuditEntry> entry = ArgumentCaptor.forClass(AuditEntry.class);
        verify(auditLog).record(entry.capture());
        assertEquals(AuditOperation.SURVEY_DEADLINE_EXTENDED, entry.getValue().getOperation());
        assertEquals("学生反映打不开", entry.getValue().getReason());
        assertTrue(entry.getValue().getChanges().contains("进行中"));
    }

    @Test
    void extendDeadlineRejectsShorterOrPastDeadline() {
        Survey survey = draft(11L);
        survey.setStatus(SurveyStatus.PUBLISHED);
        Instant current = Instant.now().plusSeconds(7200);
        survey.setDeadline(current);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));

        assertThrows(BizException.class, () -> service.extendDeadline(11L,
                new SurveyDeadlineRequest(current.minusSeconds(60).toString(), null)));
        assertThrows(BizException.class, () -> service.extendDeadline(11L,
                new SurveyDeadlineRequest(Instant.now().minusSeconds(60).toString(), null)));
        assertEquals(current, survey.getDeadline());
        verify(auditLog, never()).record(any());
    }

    @Test
    void closeEarlyStopsAcceptingResponsesAndWritesAudit() {
        Survey survey = draft(11L);
        survey.setStatus(SurveyStatus.PUBLISHED);
        survey.setDeadline(Instant.now().plusSeconds(7200));
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of());

        service.closeEarly(11L, new SurveyCloseRequest("活动取消"));

        assertEquals(SurveyStatus.CLOSED, survey.getStatus());
        ArgumentCaptor<AuditEntry> entry = ArgumentCaptor.forClass(AuditEntry.class);
        verify(auditLog).record(entry.capture());
        assertEquals(AuditOperation.SURVEY_CLOSED_EARLY, entry.getValue().getOperation());
        assertEquals("活动取消", entry.getValue().getReason());
    }

    @Test
    void closeEarlyRejectsSurveyThatIsNotPublished() {
        Survey survey = draft(11L);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));

        assertThrows(BizException.class, () -> service.closeEarly(11L, null));
        assertEquals(SurveyStatus.DRAFT, survey.getStatus());
        verify(auditLog, never()).record(any());
    }

    @Test
    void autoCloseOnlyClosesExpiredPublishedSurveyAndLogsAsSystem() {
        Survey expired = draft(11L);
        expired.setStatus(SurveyStatus.PUBLISHED);
        expired.setDeadline(Instant.now().minusSeconds(1));
        when(surveys.findById(11L)).thenReturn(Optional.of(expired));

        service.autoCloseOne(11L);

        assertEquals(SurveyStatus.CLOSED, expired.getStatus());
        ArgumentCaptor<AuditEntry> entry = ArgumentCaptor.forClass(AuditEntry.class);
        verify(auditLog).record(entry.capture());
        assertEquals(AuditOperation.SURVEY_AUTO_CLOSED, entry.getValue().getOperation());
        assertTrue(entry.getValue().isSystem());
    }
}

