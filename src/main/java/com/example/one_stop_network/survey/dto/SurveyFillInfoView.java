package com.example.one_stop_network.survey.dto;

/**
 * 填报资格与当前状态：学生打开问卷填写页时先读这个，
 * 学号由登录态自动带出，前端不再让用户手输。
 *
 * @param studentNo      登录账号在学生库中的学号；未收录时为 null
 * @param inRoster       是否在学生库中（未被移出名单）
 * @param frozen         是否毕业冻结
 * @param boundStudentId 该问卷是否绑定学号（一人一份）
 * @param status         当前答卷状态：DRAFT / SUBMITTED / WITHDRAWN，未填过为 null
 * @param canDraft       是否还能保存草稿
 * @param canSubmit      是否还能正式提交
 * @param message        页面直接展示的提示；可填时为空
 */
public record SurveyFillInfoView(
        Long responseId,
        String studentNo,
        String className,
        boolean inRoster,
        boolean frozen,
        boolean boundStudentId,
        String status,
        String statusLabel,
        boolean canDraft,
        boolean canSubmit,
        String message) {
}
