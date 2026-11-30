package com.example.one_stop_network.survey.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import com.example.one_stop_network.survey.dto.SubmitResponseRequest;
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
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;

class SurveyResponseServiceTest {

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

    private final CurrentUser student = new CurrentUser(9L, "2023001", "李同学", Set.of(RoleType.STUDENT.authority()));
    private final CurrentUser admin = new CurrentUser(1L, "admin", "王老师", Set.of(RoleType.ADMIN.authority()));

    {
        when(currentUser.requireCurrentUser()).thenReturn(student);
        // 新建答卷时给个 ID，模拟数据库自增
        when(responses.saveAndFlush(any(SurveyResponse.class))).thenAnswer(invocation -> {
            SurveyResponse row = invocation.getArgument(0);
            if (row.getId() == null) ReflectionTestUtils.setField(row, "id", 42L);
            return row;
        });
    }

    private Survey publishedSurvey(boolean bindStudent) {
        Survey survey = new Survey();
        survey.setTitle("问卷");
        survey.setCreatorId(7L);
        survey.setCreatorName("王老师");
        survey.setStatus(SurveyStatus.PUBLISHED);
        survey.setBindStudentId(bindStudent);
        survey.setDeadline(Instant.now().plusSeconds(3600));
        ReflectionTestUtils.setField(survey, "id", 11L);
        return survey;
    }

    private SurveyQuestion choiceQuestion(Survey survey, long id) {
        SurveyQuestion question = new SurveyQuestion();
        question.setSurvey(survey);
        question.setType(QuestionType.SINGLE_CHOICE);
        question.setTitle("最常去哪个食堂");
        question.setRequired(true);
        question.setOptions("[\"一食堂\",\"二食堂\"]");
        ReflectionTestUtils.setField(question, "id", id);
        return question;
    }

    private SurveyQuestion fileQuestion(Survey survey, long id) {
        SurveyQuestion question = new SurveyQuestion();
        question.setSurvey(survey);
        question.setType(QuestionType.FILE);
        question.setTitle("上传证明");
        question.setRequired(false);
        question.setMaxFiles(2);
        question.setMaxFileSizeMb(5);
        question.setAllowedFileTypes("png,jpg,pdf");
        ReflectionTestUtils.setField(question, "id", id);
        return question;
    }

    private SurveyResponse existingRow(SurveyResponseStatus status) {
        SurveyResponse row = new SurveyResponse();
        ReflectionTestUtils.setField(row, "id", 42L);
        row.setSurveyId(11L);
        row.setRespondentId(9L);
        row.setRespondentName("李同学");
        row.setStudentNo("2023001");
        row.setStatus(status);
        return row;
    }

    private void rosterStudent(boolean frozen) {
        when(directory.findByUserId(9L)).thenReturn(Optional.of(
                new SurveyStudentDirectory.StudentIdentity("2023001", "2023级1班", true, frozen)));
    }

    private static SubmitResponseRequest.AnswerItem single(long questionId, Integer index) {
        return new SubmitResponseRequest.AnswerItem(questionId, index, null, null, null, null);
    }

    @Test
    void submitPersistsOneAnswerRowPerAnsweredQuestion() {
        Survey survey = publishedSurvey(false);
        SurveyQuestion first = choiceQuestion(survey, 101L);
        SurveyQuestion second = new SurveyQuestion();
        second.setSurvey(survey);
        second.setType(QuestionType.TEXT);
        second.setTitle("建议");
        ReflectionTestUtils.setField(second, "id", 102L);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(first, second));

        service.submit(11L, new SubmitResponseRequest(null, List.of(
                single(101L, 1),
                new SubmitResponseRequest.AnswerItem(102L, null, null, "希望多开窗口", null, null))));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SurveyAnswer>> saved = ArgumentCaptor.forClass(List.class);
        verify(answers).saveAll(saved.capture());
        assertEquals(2, saved.getValue().size());
        assertEquals(1, saved.getValue().get(0).getOptionIndex());
        assertEquals("希望多开窗口", saved.getValue().get(1).getTextContent());
    }

    @Test
    void submitWritesSubmitLog() {
        Survey survey = publishedSurvey(false);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(choiceQuestion(survey, 101L)));

        service.submit(11L, new SubmitResponseRequest(null, List.of(single(101L, 0))));

        ArgumentCaptor<SurveyResponseLog> log = ArgumentCaptor.forClass(SurveyResponseLog.class);
        verify(responseLogs).save(log.capture());
        assertEquals(ResponseLogAction.SUBMIT, log.getValue().getAction());
        assertEquals(9L, log.getValue().getActorId());
        assertEquals("STUDENT", log.getValue().getActorRole());
    }

    @Test
    void requiredQuestionMustBeAnswered() {
        Survey survey = publishedSurvey(false);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(choiceQuestion(survey, 101L)));

        BizException error = assertThrows(BizException.class,
                () -> service.submit(11L, new SubmitResponseRequest(null, List.of())));
        assertEquals(400, error.getCode());
        verify(answers, never()).saveAll(anyCollection());
    }

    @Test
    void draftAllowsMissingRequiredAndReplacesAnswers() {
        Survey survey = publishedSurvey(false);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(choiceQuestion(survey, 101L)));

        service.saveDraft(11L, new SubmitResponseRequest(null, List.of()));

        // 草稿清空旧答案，且不因必填报错
        verify(answers).deleteByResponseIdIn(List.of(42L));
        verify(answers, never()).saveAll(anyCollection());
        ArgumentCaptor<SurveyResponse> saved = ArgumentCaptor.forClass(SurveyResponse.class);
        verify(responses, atLeastOnce()).saveAndFlush(saved.capture());
        assertEquals(SurveyResponseStatus.DRAFT, saved.getValue().getStatus());
        ArgumentCaptor<SurveyResponseLog> log = ArgumentCaptor.forClass(SurveyResponseLog.class);
        verify(responseLogs).save(log.capture());
        assertEquals(ResponseLogAction.SAVE_DRAFT, log.getValue().getAction());
    }

    @Test
    void draftCanBeSavedRepeatedlyOnSameRow() {
        Survey survey = publishedSurvey(false);
        SurveyResponse row = existingRow(SurveyResponseStatus.DRAFT);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(choiceQuestion(survey, 101L)));
        when(responses.findFirstBySurveyIdAndRespondentId(11L, 9L)).thenReturn(Optional.of(row));

        service.saveDraft(11L, new SubmitResponseRequest(null, List.of(single(101L, 0))));
        service.saveDraft(11L, new SubmitResponseRequest(null, List.of(single(101L, 1))));

        verify(responses, never()).save(any(SurveyResponse.class)); // 只更新，不新建
        verify(responseLogs, times(2)).save(any(SurveyResponseLog.class));
        verify(answers, times(2)).deleteByResponseIdIn(List.of(42L));
    }

    @Test
    void submittedResponseRejectsSecondSubmit() {
        Survey survey = publishedSurvey(false);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(responses.findFirstBySurveyIdAndRespondentId(11L, 9L))
                .thenReturn(Optional.of(existingRow(SurveyResponseStatus.SUBMITTED)));

        BizException error = assertThrows(BizException.class,
                () -> service.submit(11L, new SubmitResponseRequest(null, List.of())));
        assertEquals(409, error.getCode());
        assertEquals("你已提交，请勿重复填报", error.getMessage());
    }

    @Test
    void submitAfterWithdrawReusesSameRow() {
        Survey survey = publishedSurvey(false);
        SurveyResponse row = existingRow(SurveyResponseStatus.WITHDRAWN);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(choiceQuestion(survey, 101L)));
        when(responses.findFirstBySurveyIdAndRespondentId(11L, 9L)).thenReturn(Optional.of(row));

        Long id = service.submit(11L, new SubmitResponseRequest(null, List.of(single(101L, 1))));

        assertEquals(42L, id);
        assertEquals(SurveyResponseStatus.SUBMITTED, row.getStatus());
        assertNull(row.getWithdrawReason());
        verify(responses, never()).save(any(SurveyResponse.class));
    }

    @Test
    void boundSurveyTakesStudentNoFromLoginNotFromRequest() {
        Survey survey = publishedSurvey(true);
        rosterStudent(false);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(choiceQuestion(survey, 101L)));

        service.submit(11L, new SubmitResponseRequest("随便填的学号", List.of(single(101L, 0))));

        ArgumentCaptor<SurveyResponse> saved = ArgumentCaptor.forClass(SurveyResponse.class);
        verify(responses, atLeastOnce()).saveAndFlush(saved.capture());
        assertEquals("2023001", saved.getValue().getStudentNo());
    }

    @Test
    void boundSurveyRejectsAccountOutsideRoster() {
        Survey survey = publishedSurvey(true);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));

        BizException error = assertThrows(BizException.class,
                () -> service.submit(11L, new SubmitResponseRequest("2023001", List.of())));
        assertEquals(400, error.getCode());
        assertTrue(error.getMessage().contains("学生库"));
        verify(responses, never()).saveAndFlush(any());
    }

    @Test
    void studentRemovedFromRosterCannotSubmit() {
        Survey survey = publishedSurvey(true);
        when(directory.findByUserId(9L)).thenReturn(Optional.of(
                new SurveyStudentDirectory.StudentIdentity("2023001", "2023级1班", false, false)));
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));

        assertThrows(BizException.class,
                () -> service.submit(11L, new SubmitResponseRequest("2023001", List.of())));
        verify(responses, never()).saveAndFlush(any());
    }

    @Test
    void frozenAccountCannotSubmit() {
        Survey survey = publishedSurvey(false);
        rosterStudent(true);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));

        BizException error = assertThrows(BizException.class,
                () -> service.submit(11L, new SubmitResponseRequest(null, List.of())));
        assertEquals(403, error.getCode());
        assertTrue(error.getMessage().contains("冻结"));
    }

    @Test
    void studentNoAlreadyUsedByAnotherAccountIsRejected() {
        Survey survey = publishedSurvey(true);
        rosterStudent(false);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        SurveyResponse other = existingRow(SurveyResponseStatus.SUBMITTED);
        ReflectionTestUtils.setField(other, "id", 77L);
        when(responses.findBySurveyIdAndStudentNo(11L, "2023001")).thenReturn(Optional.of(other));

        BizException error = assertThrows(BizException.class,
                () -> service.submit(11L, new SubmitResponseRequest(null, List.of())));
        assertEquals(409, error.getCode());
        assertTrue(error.getMessage().contains("学号"));
    }

    @Test
    void withdrawMarksWithdrawnAndClearsAnswers() {
        Survey survey = publishedSurvey(false);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(currentUser.requireCurrentUser()).thenReturn(admin);
        SurveyResponse row = existingRow(SurveyResponseStatus.SUBMITTED);
        when(responses.findById(42L)).thenReturn(Optional.of(row));

        service.withdraw(11L, 42L, "学生填错了");

        assertEquals(SurveyResponseStatus.WITHDRAWN, row.getStatus());
        assertEquals("学生填错了", row.getWithdrawReason());
        assertEquals("admin", row.getWithdrawnBy());
        assertNotNull(row.getWithdrawnAt());
        verify(answers).deleteByResponseIdIn(List.of(42L));
        ArgumentCaptor<SurveyResponseLog> log = ArgumentCaptor.forClass(SurveyResponseLog.class);
        verify(responseLogs).save(log.capture());
        assertEquals(ResponseLogAction.WITHDRAW, log.getValue().getAction());
        assertEquals("学生填错了", log.getValue().getReason());
        assertEquals("ADMIN", log.getValue().getActorRole());
    }

    @Test
    void withdrawDraftIsRejected() {
        Survey survey = publishedSurvey(false);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(currentUser.requireCurrentUser()).thenReturn(admin);
        when(responses.findById(42L)).thenReturn(Optional.of(existingRow(SurveyResponseStatus.DRAFT)));

        BizException error = assertThrows(BizException.class, () -> service.withdraw(11L, 42L, null));
        assertEquals(409, error.getCode());
    }

    @Test
    void withdrawRequiresAdminOrCreator() {
        Survey survey = publishedSurvey(false);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));

        BizException error = assertThrows(BizException.class, () -> service.withdraw(11L, 42L, null));
        assertEquals(403, error.getCode());
    }

    @Test
    void fillInfoReportsAlreadySubmitted() {
        Survey survey = publishedSurvey(true);
        rosterStudent(false);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(responses.findFirstBySurveyIdAndRespondentId(11L, 9L))
                .thenReturn(Optional.of(existingRow(SurveyResponseStatus.SUBMITTED)));

        var info = service.fillInfo(11L);

        assertEquals("SUBMITTED", info.status());
        assertFalse(info.canSubmit());
        assertFalse(info.canDraft());
        assertEquals("2023001", info.studentNo());
        assertEquals("你已提交，请勿重复填报", info.message());
    }

    @Test
    void fillInfoSkipsGetWithNoResponse() {
        Survey survey = publishedSurvey(false);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));

        var info = service.fillInfo(11L);

        assertNull(info.responseId());
        assertTrue(info.canSubmit());
        assertNull(info.message());
    }

    @Test
    void unpublishedSurveyRejectsSubmission() {
        Survey survey = publishedSurvey(false);
        survey.setStatus(SurveyStatus.DRAFT);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));

        assertThrows(BizException.class,
                () -> service.submit(11L, new SubmitResponseRequest(null, List.of())));
        verify(responses, never()).saveAndFlush(any());
    }

    @Test
    void fileStillWatermarkingBlocksSubmissionButNotDraft() {
        Survey survey = publishedSurvey(false);
        SurveyQuestion question = fileQuestion(survey, 103L);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(question));
        SurveyFile file = new SurveyFile();
        file.setSurveyId(11L);
        file.setQuestionId(103L);
        file.setUploaderId(9L);
        file.setStatus(SurveyFileStatus.PROCESSING);
        when(files.findById(500L)).thenReturn(Optional.of(file));

        SubmitResponseRequest req = new SubmitResponseRequest(null, List.of(
                new SubmitResponseRequest.AnswerItem(103L, null, null, null, null, List.of(500L))));

        BizException error = assertThrows(BizException.class, () -> service.submit(11L, req));
        assertEquals(409, error.getCode());

        // 草稿允许附件还在生成水印
        assertDoesNotThrow(() -> service.saveDraft(11L, req));
    }

    @Test
    void fileUploadedByAnotherUserIsRejected() {
        Survey survey = publishedSurvey(false);
        SurveyQuestion question = fileQuestion(survey, 103L);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(question));
        SurveyFile file = new SurveyFile();
        file.setSurveyId(11L);
        file.setQuestionId(103L);
        file.setUploaderId(8L);
        file.setStatus(SurveyFileStatus.READY);
        when(files.findById(500L)).thenReturn(Optional.of(file));

        BizException error = assertThrows(BizException.class, () -> service.submit(11L,
                new SubmitResponseRequest(null, List.of(new SubmitResponseRequest.AnswerItem(
                        103L, null, null, null, null, List.of(500L))))));
        assertEquals(403, error.getCode());
    }

    @Test
    void tooManyFilesRejected() {
        Survey survey = publishedSurvey(false);
        SurveyQuestion question = fileQuestion(survey, 103L);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(question));

        assertThrows(BizException.class, () -> service.submit(11L,
                new SubmitResponseRequest(null, List.of(new SubmitResponseRequest.AnswerItem(
                        103L, null, null, null, null, List.of(1L, 2L, 3L))))));
        verify(files, never()).findById(any());
    }

    @Test
    void choiceIndexOutOfRangeIsRejected() {
        Survey survey = publishedSurvey(false);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(choiceQuestion(survey, 101L)));

        assertThrows(BizException.class,
                () -> service.submit(11L, new SubmitResponseRequest(null, List.of(single(101L, 5)))));
    }

    @Test
    void unknownQuestionInPayloadIsRejected() {
        Survey survey = publishedSurvey(false);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(choiceQuestion(survey, 101L)));

        assertThrows(BizException.class,
                () -> service.submit(11L, new SubmitResponseRequest(null, List.of(single(999L, 0)))));
    }
}
