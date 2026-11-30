package com.example.one_stop_network.survey.dto;

import java.util.List;

/**
 * 发布前校验结果（5.x.1）。
 *
 * 逐题扫描、一次性汇总，便于前端按题目定位标红：
 * - valid：没有阻断项（ERROR）即为 true，只有提醒（WARN）时仍可发布；
 * - issues：按题目顺序排列，管理员可逐条点击跳到对应题目修改。
 *
 * 注意：本问卷不设分值，题目不带权重与得分，因此这里不校验任何
 * 「计分规则 / 判分方式」；打分题的分值范围只描述量表刻度（如 1~5 分）。
 */
public record SurveyValidationView(boolean valid, List<Issue> issues) {

    public record Issue(
            /** 题目 ID，前端据此定位并标红；整卷级问题为 null */
            Long questionId,
            /** 题目序号，与编辑器里的编号一致 */
            int sortOrder,
            String questionTitle,
            /** ERROR 阻断发布；WARN 仅提醒 */
            String level,
            String message) {
    }

    public static final String LEVEL_ERROR = "ERROR";
    public static final String LEVEL_WARN = "WARN";

    public static SurveyValidationView of(List<Issue> issues) {
        boolean valid = issues.stream().noneMatch(i -> LEVEL_ERROR.equals(i.level()));
        return new SurveyValidationView(valid, issues);
    }
}
