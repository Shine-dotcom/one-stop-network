package com.example.one_stop_network.survey.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import com.example.one_stop_network.survey.dto.SubmitResponseRequest;
import com.example.one_stop_network.survey.entity.Survey;
import com.example.one_stop_network.survey.enums.SurveyStatus;
import com.example.one_stop_network.survey.repository.SurveyAnswerRepository;
import com.example.one_stop_network.survey.repository.SurveyQuestionRepository;
import com.example.one_stop_network.survey.repository.SurveyRepository;
import com.example.one_stop_network.survey.repository.SurveyResponseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * 答卷（模块三 5.1/5.2 大框架）。
 *
 * 职责：
 * - 提交答卷：状态必须是 PUBLISHED 且未到截止时间；必填项校验；
 * - 一人一份：绑定学号问卷按学号查重（survey_id + student_no），未绑定问卷按用户查重；
 * - 删除问卷时同步清除答卷与答案。
 *
 * TODO（细分实现）：
 * - 各题型答案的字段映射与落库（SurveyAnswer）；
 * - 文件上传题与文件存储模块对接；
 * - 答卷明细查看（创建者/管理员）。
 */
@Service
public class SurveyResponseService {

    private final SurveyRepository surveyRepository;
    private final SurveyQuestionRepository questionRepository;
    private final SurveyResponseRepository responseRepository;
    private final SurveyAnswerRepository answerRepository;
    private final CurrentUserResolver currentUserResolver;

    public SurveyResponseService(SurveyRepository surveyRepository,
                                 SurveyQuestionRepository questionRepository,
                                 SurveyResponseRepository responseRepository,
                                 SurveyAnswerRepository answerRepository,
                                 CurrentUserResolver currentUserResolver) {
        this.surveyRepository = surveyRepository;
        this.questionRepository = questionRepository;
        this.responseRepository = responseRepository;
        this.answerRepository = answerRepository;
        this.currentUserResolver = currentUserResolver;
    }

    @Transactional
    public Long submit(Long surveyId, SubmitResponseRequest req) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        Survey survey = surveyRepository.findById(surveyId)
                .orElseThrow(() -> BizException.notFound("问卷不存在"));

        // 已关闭或已到截止时间：不再接收答卷
        if (survey.getStatus() != SurveyStatus.PUBLISHED) {
            throw BizException.badRequest("问卷未发布或已关闭");
        }
        if (survey.getDeadline() != null && survey.getDeadline().isBefore(Instant.now())) {
            throw BizException.badRequest("问卷已过截止时间");
        }

        // 一人一份，防止重复填报
        if (Boolean.TRUE.equals(survey.getBindStudentId())) {
            String studentNo = req.studentNo();
            if (studentNo == null || studentNo.isBlank()) {
                throw BizException.badRequest("该问卷绑定学号，学号必填");
            }
            responseRepository.findBySurveyIdAndStudentNo(surveyId, studentNo).ifPresent(r -> {
                throw BizException.badRequest("该学号已提交过答卷");
            });
        } else if (responseRepository.existsBySurveyIdAndRespondentId(surveyId, user.id())) {
            throw BizException.badRequest("您已提交过答卷");
        }

        // TODO：必填项校验 + SurveyAnswer 落库 + 文件题与文件存储对接
        // TODO：DB 唯一约束兜底（survey_id, student_no）
        throw new UnsupportedOperationException("答卷落库待细分实现");
    }

    /** 问卷物理删除时同步清除答卷 */
    @Transactional
    public void deleteBySurvey(Long surveyId) {
        List<Long> responseIds = responseRepository.findBySurveyIdOrderByIdDesc(surveyId)
                .stream().map(r -> r.getId()).toList();
        if (!responseIds.isEmpty()) {
            answerRepository.deleteByResponseIdIn(responseIds);
        }
        responseRepository.deleteBySurveyId(surveyId);
    }
}
