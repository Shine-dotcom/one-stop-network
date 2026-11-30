package com.example.one_stop_network.survey.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 问卷统计报表视图（5.x：结果可视化与权限）。
 *
 * <p>只统计状态为 SUBMITTED 的答卷：草稿与已撤回答卷不计入回收总量，避免同一人反复保存
 * 把样本量算大。选择题的 optionCounts 保留题目选项顺序（含 0 人选项）；多选题按「选择人次」
 * 统计，因此各选项占比之和可能超过 100%。</p>
 *
 * <p>权限：仅问卷创建者本人与管理员可获取（按 creatorId 隔离），学生与其他角色无接口权限。</p>
 */
public record SurveyReportView(
        Long surveyId,
        String surveyTitle,
        long totalResponses,
        Instant generatedAt,
        String generatedBy,
        List<QuestionReport> questions) {

    /**
     * 单题统计。
     *
     * <ul>
     *   <li>optionCounts：选项名 → 人数 / 人次（饼图、柱状图数据，保持选项顺序）；</li>
     *   <li>averageScore / scoreDistribution：打分题均值与各分值人数（直方图原始数据）；</li>
     *   <li>texts：填空题原文列表（按提交先后），不生成图表；</li>
     *   <li>fileCount：文件题已引用附件数，不生成图表；</li>
     *   <li>chartTypes：该题支持的图表类型，空列表表示只做文字汇总。</li>
     * </ul>
     */
    public record QuestionReport(
            Long questionId,
            int sortOrder,
            String questionTitle,
            String type,
            int optionCount,
            long answeredCount,
            Map<String, Long> optionCounts,
            Integer scoreMin,
            Integer scoreMax,
            Double averageScore,
            List<ScoreBin> scoreDistribution,
            List<String> texts,
            long fileCount,
            List<String> chartTypes) {
    }

    /** 直方图原始分箱：score 表示单个分值的人数。 */
    public record ScoreBin(int score, long count) {
    }
}
