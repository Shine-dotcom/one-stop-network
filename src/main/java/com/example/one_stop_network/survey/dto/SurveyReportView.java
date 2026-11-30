package com.example.one_stop_network.survey.dto;

import java.util.List;
import java.util.Map;

/**
 * 问卷统计报表视图（仅创建者与管理员可见）。
 *
 * - 饼图/柱状图数据按题目类型给出 series；
 * - 图片导出由前端/服务端渲染后下载（SurveyReportService.exportImage）。
 */
public record SurveyReportView(
        Long surveyId,
        String surveyTitle,
        long totalResponses,
        List<QuestionReport> questions) {

    /**
     * 单题统计：optionCounts 供饼图/柱状图使用；scores 供打分题求平均；
     * texts 为填空原文列表。
     */
    public record QuestionReport(
            Long questionId,
            String questionTitle,
            String type,
            Map<String, Long> optionCounts,
            Double averageScore,
            List<String> texts) {
    }
}
