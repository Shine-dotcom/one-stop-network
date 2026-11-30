package com.example.one_stop_network.survey.service;

import com.example.one_stop_network.evaluation.audit.AuditEntry;
import com.example.one_stop_network.evaluation.audit.EvaluationAuditService;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import com.example.one_stop_network.survey.entity.Survey;
import com.example.one_stop_network.survey.entity.SurveyAnswer;
import com.example.one_stop_network.survey.entity.SurveyQuestion;
import com.example.one_stop_network.survey.entity.SurveyResponse;
import com.example.one_stop_network.survey.enums.QuestionType;
import com.example.one_stop_network.survey.enums.SurveyResponseStatus;
import com.example.one_stop_network.survey.enums.SurveyStatus;
import com.example.one_stop_network.survey.repository.SurveyAnswerRepository;
import com.example.one_stop_network.survey.repository.SurveyFileRepository;
import com.example.one_stop_network.survey.repository.SurveyQuestionRepository;
import com.example.one_stop_network.survey.repository.SurveyRepository;
import com.example.one_stop_network.survey.repository.SurveyResponseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 导出链路：自定义文件名、默认命名回退、包内统一命名与审计留痕。
 * 数据与仓储全部 mock，只验证「命名 + 打包结构 + 审计」这三件本需求关心的事。
 */
class SurveyReportServiceTest {

    private final SurveyRepository surveys = mock(SurveyRepository.class);
    private final SurveyQuestionRepository questions = mock(SurveyQuestionRepository.class);
    private final SurveyResponseRepository responses = mock(SurveyResponseRepository.class);
    private final SurveyAnswerRepository answers = mock(SurveyAnswerRepository.class);
    private final SurveyFileRepository files = mock(SurveyFileRepository.class);
    private final CurrentUserResolver currentUser = mock(CurrentUserResolver.class);
    private final EvaluationAuditService auditLog = mock(EvaluationAuditService.class);

    private final SurveyReportService service = new SurveyReportService(surveys, questions, responses,
            answers, files, currentUser, auditLog, JsonMapper.builder().build());

    private final CurrentUser admin = new CurrentUser(1L, "admin", "王老师",
            Set.of(RoleType.ADMIN.authority()));

    @BeforeEach
    void setUp() {
        when(currentUser.requireCurrentUser()).thenReturn(admin);
        when(auditLog.record(any(AuditEntry.class))).thenReturn(1L);

        Survey survey = new Survey();
        survey.setTitle("满意度调查");
        survey.setCreatorId(1L);
        survey.setCreatorName("王老师");
        survey.setStatus(SurveyStatus.PUBLISHED);
        ReflectionTestUtils.setField(survey, "id", 11L);
        when(surveys.findById(11L)).thenReturn(Optional.of(survey));

        SurveyQuestion choice = question(101L, 1, QuestionType.SINGLE_CHOICE, "你满意吗",
                "[\"满意\",\"不满意\"]");
        SurveyQuestion text = question(102L, 2, QuestionType.TEXT, "有什么建议", null);
        when(questions.findBySurveyIdOrderBySortOrderAsc(11L)).thenReturn(List.of(choice, text));

        SurveyResponse response = new SurveyResponse();
        response.setSurveyId(11L);
        response.setRespondentId(9L);
        response.setRespondentName("李同学");
        response.setStudentNo("2023001");
        response.setStatus(SurveyResponseStatus.SUBMITTED);
        response.setSubmittedAt(Instant.parse("2026-11-30T10:00:00Z"));
        ReflectionTestUtils.setField(response, "id", 501L);
        when(responses.findBySurveyIdOrderByIdDesc(11L)).thenReturn(List.of(response));

        SurveyAnswer choiceAnswer = new SurveyAnswer();
        choiceAnswer.setResponseId(501L);
        choiceAnswer.setQuestionId(101L);
        choiceAnswer.setOptionIndex(0);
        SurveyAnswer textAnswer = new SurveyAnswer();
        textAnswer.setResponseId(501L);
        textAnswer.setQuestionId(102L);
        textAnswer.setTextContent("很好");
        when(answers.findByQuestionIdIn(anyList())).thenReturn(List.of(choiceAnswer, textAnswer));
        when(files.findByIdInAndSurveyId(anyCollection(), eq(11L))).thenReturn(List.of());
    }

    @Test
    void statisticsExportUsesCustomFileNameAndWritesAudit() {
        SurveyReportService.ExportFile file = service.exportStatistics(11L, "我的统计");

        assertEquals("我的统计.xlsx", file.filename());
        assertTrue(isZip(file.content()), "xlsx 本质是 zip 容器");

        ArgumentCaptor<AuditEntry> captor = ArgumentCaptor.forClass(AuditEntry.class);
        verify(auditLog).record(captor.capture());
        String remark = captor.getValue().getRemark();
        assertTrue(remark.contains("自定义名称：我的统计"));
        assertTrue(remark.contains("实际文件名：我的统计.xlsx"));
    }

    @Test
    void blankNameFallsBackToSurveyTitleAndExportTime() {
        SurveyReportService.ExportFile file = service.exportResponses(11L, "///");

        assertTrue(file.filename().startsWith("满意度调查_"), file.filename());
        assertTrue(file.filename().endsWith(".xlsx"));
        assertTrue(isZip(file.content()));
    }

    @Test
    void chartsExportNamesEntriesWithUnifiedPrefixAndSequence() throws Exception {
        SurveyReportService.ExportFile file = service.exportCharts(11L, "图表");

        assertEquals("图表.zip", file.filename());
        List<String> names = zipEntries(file.content());
        assertEquals(List.of("图表_01_第1题-你满意吗.png"), names);
    }

    @Test
    void packageExportUsesContinuousSequenceForEveryEntry() throws Exception {
        SurveyReportService.ExportFile file = service.exportPackage(11L, "归档");

        assertEquals("归档.zip", file.filename());
        List<String> names = zipEntries(file.content());
        assertEquals(List.of(
                "归档_01_统计报表.xlsx",
                "归档_02_答卷清单.xlsx",
                "归档_03_第1题-你满意吗.png",
                "归档_04_说明.txt"), names);
    }

    @Test
    void escapedNameIsFilteredAndStillExports() {
        SurveyReportService.ExportFile file = service.exportStatistics(11L, " 统计/报表:*?");

        assertEquals("统计报表.xlsx", file.filename());
        assertFalse(file.content().length == 0);
    }

    private static SurveyQuestion question(Long id, int sortOrder, QuestionType type,
                                           String title, String options) {
        SurveyQuestion question = new SurveyQuestion();
        question.setType(type);
        question.setTitle(title);
        question.setSortOrder(sortOrder);
        question.setRequired(true);
        question.setOptions(options);
        ReflectionTestUtils.setField(question, "id", id);
        return question;
    }

    private static boolean isZip(byte[] content) {
        return content.length > 2 && content[0] == 'P' && content[1] == 'K';
    }

    private static List<String> zipEntries(byte[] content) throws Exception {
        List<String> names = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                names.add(entry.getName());
            }
        }
        return names;
    }
}
