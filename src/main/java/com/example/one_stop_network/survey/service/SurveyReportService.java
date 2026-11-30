package com.example.one_stop_network.survey.service;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.news.enums.RoleType;
import com.example.one_stop_network.security.CurrentUser;
import com.example.one_stop_network.security.CurrentUserResolver;
import com.example.one_stop_network.survey.dto.SurveyReportView;
import com.example.one_stop_network.survey.repository.SurveyAnswerRepository;
import com.example.one_stop_network.survey.repository.SurveyRepository;
import com.example.one_stop_network.survey.repository.SurveyResponseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 数据报表（模块三 5.3 + 5.2 可视化大框架）。
 *
 * 职责：
 * - 汇总统计：按题目维度输出饼图/柱状图数据（SurveyReportView）；
 * - 图片导出：报表渲染为图片下载，文件名支持自定义命名；
 * - 权限：图表与导出仅问卷创建者与管理员可见/可用。
 *
 * TODO（细分实现）：
 * - 各题型统计聚合（单选/多选计数、打分均值、填空原文列表）；
 * - 导出图片生成（服务端渲染或前端 ECharts 截图）；
 * - 按角色管控导出范围。
 */
@Service
public class SurveyReportService {

    private final SurveyRepository surveyRepository;
    private final SurveyResponseRepository responseRepository;
    private final SurveyAnswerRepository answerRepository;
    private final CurrentUserResolver currentUserResolver;

    public SurveyReportService(SurveyRepository surveyRepository,
                               SurveyResponseRepository responseRepository,
                               SurveyAnswerRepository answerRepository,
                               CurrentUserResolver currentUserResolver) {
        this.surveyRepository = surveyRepository;
        this.responseRepository = responseRepository;
        this.answerRepository = answerRepository;
        this.currentUserResolver = currentUserResolver;
    }

    /** 报表：仅问卷创建者与管理员可查看 */
    @Transactional(readOnly = true)
    public SurveyReportView report(Long surveyId) {
        assertCanView(surveyId);
        long total = responseRepository.countBySurveyId(surveyId);
        // TODO：按题目聚合 optionCounts / averageScore / texts（饼图、柱状图数据）
        return new SurveyReportView(surveyId,
                surveyRepository.findById(surveyId)
                        .map(com.example.one_stop_network.survey.entity.Survey::getTitle)
                        .orElse(""),
                total, List.of());
    }

    /** 报表导出图片：仅创建者与管理员；fileName 支持自定义命名 */
    @Transactional(readOnly = true)
    public byte[] exportImage(Long surveyId, String fileName) {
        assertCanView(surveyId);
        // TODO：生成 PNG（服务端渲染）或返回前端截图
        throw new UnsupportedOperationException("报表图片导出待细分实现");
    }

    private void assertCanView(Long surveyId) {
        CurrentUser user = currentUserResolver.requireCurrentUser();
        boolean admin = user.hasRole(RoleType.ADMIN) || user.hasRole(RoleType.SUPER_ADMIN);
        boolean creator = surveyRepository.findById(surveyId)
                .map(s -> s.getCreatorId().equals(user.id()))
                .orElse(false);
        if (!admin && !creator) {
            throw BizException.forbidden("图表仅问卷创建者与管理员查看");
        }
    }
}
