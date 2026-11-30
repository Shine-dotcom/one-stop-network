package com.example.one_stop_network.survey.controller;

import com.example.one_stop_network.survey.dto.SubmitResponseRequest;
import com.example.one_stop_network.survey.dto.SurveyFillInfoView;
import com.example.one_stop_network.survey.dto.SurveyResponseLogView;
import com.example.one_stop_network.survey.dto.SurveyResponseView;
import com.example.one_stop_network.survey.dto.WithdrawResponseRequest;
import com.example.one_stop_network.survey.service.SurveyResponseService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 答卷接口：
 * <ul>
 *   <li>填报资格：学号由登录态带出，页面据此决定能否填写、是否提示已提交；</li>
 *   <li>保存草稿：可反复覆盖，不校验必填；</li>
 *   <li>正式提交：一次定稿，重复提交返回「你已提交，请勿重复填报」；</li>
 *   <li>我的答卷、全部答卷、答卷日志；</li>
 *   <li>管理员撤回：撤回后学生可重填。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/surveys/{surveyId}/responses")
public class SurveyResponseController {

    private final SurveyResponseService responseService;

    public SurveyResponseController(SurveyResponseService responseService) {
        this.responseService = responseService;
    }

    /** 填报资格与当前答卷状态（学号来自登录态，前端不再要求手输） */
    @GetMapping("/fill-info")
    public SurveyFillInfoView fillInfo(@PathVariable Long surveyId) {
        return responseService.fillInfo(surveyId);
    }

    /** 保存草稿，返回答卷 ID */
    @PutMapping("/draft")
    public Long saveDraft(@PathVariable Long surveyId, @RequestBody SubmitResponseRequest req) {
        return responseService.saveDraft(surveyId, req);
    }

    /** 正式提交答卷，返回答卷 ID */
    @PostMapping
    public Long submit(@PathVariable Long surveyId, @RequestBody SubmitResponseRequest req) {
        return responseService.submit(surveyId, req);
    }

    /** 我在该问卷的答卷；未填过返回 204 */
    @GetMapping("/my")
    public ResponseEntity<SurveyResponseView> my(@PathVariable Long surveyId) {
        SurveyResponseView view = responseService.myResponse(surveyId);
        return view == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(view);
    }

    /** 全部答卷（仅创建者与管理员） */
    @GetMapping
    public List<SurveyResponseView> list(@PathVariable Long surveyId) {
        return responseService.listResponses(surveyId);
    }

    /** 答卷操作日志（仅创建者与管理员） */
    @GetMapping("/logs")
    public List<SurveyResponseLogView> logs(@PathVariable Long surveyId) {
        return responseService.listLogs(surveyId);
    }

    /** 撤回答卷（仅创建者与管理员），撤回后学生可重填 */
    @PostMapping("/{responseId}/withdraw")
    public SurveyResponseView withdraw(@PathVariable Long surveyId,
                                       @PathVariable Long responseId,
                                       @RequestBody(required = false) WithdrawResponseRequest req) {
        return responseService.withdraw(surveyId, responseId, req == null ? null : req.reason());
    }
}
