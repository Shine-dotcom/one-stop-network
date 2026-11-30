package com.example.one_stop_network.survey.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import com.example.one_stop_network.survey.dto.SubmitResponseRequest;
import com.example.one_stop_network.survey.entity.Survey;
import com.example.one_stop_network.survey.enums.SurveyStatus;
import com.example.one_stop_network.survey.repository.SurveyAnswerRepository;
import com.example.one_stop_network.survey.repository.SurveyFileRepository;
import com.example.one_stop_network.survey.repository.SurveyQuestionRepository;
import com.example.one_stop_network.survey.repository.SurveyRepository;
import com.example.one_stop_network.survey.repository.SurveyResponseLogRepository;
import com.example.one_stop_network.survey.repository.SurveyResponseRepository;
import com.example.one_stop_network.survey.student.SurveyStudentDirectory;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 5.x 截止时间自动关闭：服务端按请求时刻判定，截止后一律拒绝且不写入答卷。
 */
class SurveyDeadlineResponseTest {

    private final SurveyRepository surveys = mock(SurveyRepository.class);
    private final SurveyQuestionRepository questions = mock(SurveyQuestionRepository.class);
    private final SurveyResponseRepository responses = mock(SurveyResponseRepository.class);
    private final SurveyResponseLogRepository responseLogs = mock(SurveyResponseLogRepository.class);
    private final SurveyAnswerRepository answers = mock(SurveyAnswerRepository.class);
    private final SurveyFileRepository files = mock(SurveyFileRepository.class);
    private final SurveyStudentDirectory directory = mock(SurveyStudentDirectory.class);
    private final CurrentUserResolver currentUser = mock(CurrentUserResolver.class);
    private final SurveyResponseService service = new SurveyResponseService(surveys, questions, responses,
            responseLogs, answers, files, directory, currentUser, JsonMapper.builder().build());

    {
        when(currentUser.requireCurrentUser())
                .thenReturn(new CurrentUser(9L, "2023001", "李同学", Set.of(RoleType.STUDENT.authority())));
    }

    private Survey publishedSurvey() {
        Survey survey = new Survey();
        survey.setTitle("问卷");
        survey.setCreatorId(7L);
        survey.setCreatorName("王老师");
        survey.setStatus(SurveyStatus.PUBLISHED);
        survey.setBindStudentId(false);
        survey.setDeadline(Instant.now().plusSeconds(3600));
        ReflectionTestUtils.setField(survey, "id", 11L);
        return survey;
    }

    @Test
    void submissionAfterDeadlineIsRejectedWithCutoffMessageAndNoWrite() {
        Survey survey = publishedSurvey();
        survey.setDeadline(Instant.now().minusSeconds(1));
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));

        BizException error = assertThrows(BizException.class,
                () -> service.submit(11L, new SubmitResponseRequest(null, List.of())));

        assertTrue(error.getMessage().contains("已截止"));
        verify(responses, never()).saveAndFlush(any());
    }

    @Test
    void draftSaveAfterDeadlineIsAlsoRejected() {
        Survey survey = publishedSurvey();
        survey.setDeadline(Instant.now().minusSeconds(1));
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));

        BizException error = assertThrows(BizException.class,
                () -> service.saveDraft(11L, new SubmitResponseRequest(null, List.of())));

        assertTrue(error.getMessage().contains("已截止"));
        verify(responses, never()).saveAndFlush(any());
    }

    @Test
    void closedSurveyIsRejectedEvenWhenDeadlineNotReached() {
        Survey survey = publishedSurvey();
        survey.setStatus(SurveyStatus.CLOSED);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));

        BizException error = assertThrows(BizException.class,
                () -> service.submit(11L, new SubmitResponseRequest(null, List.of())));

        assertTrue(error.getMessage().contains("关闭"));
        verify(responses, never()).saveAndFlush(any());
    }

    @Test
    void surveyWithoutDeadlineStaysAnswerable() {
        Survey survey = publishedSurvey();
        survey.setDeadline(null);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of());

        BizException error = assertThrows(BizException.class,
                () -> service.submit(11L, new SubmitResponseRequest(null, List.of())));

        // 未设置截止时间的问卷不应被误判为已截止，后续因无题目被拦截。
        assertTrue(error.getMessage().contains("暂无题目"));
        assertEquals(400, error.getCode());
    }
}
