package com.example.one_stop_network.survey.controller;

import com.example.one_stop_network.survey.dto.SubmitResponseRequest;
import com.example.one_stop_network.survey.service.SurveyResponseService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 答卷接口（模块三 5.1 大框架）。
 * - 绑定学号问卷：一人一份，服务层防重复填报；
 * - 截止时间到达后（自动关闭）不再接收答卷。
 */
@RestController
@RequestMapping("/api/surveys/{surveyId}/responses")
public class SurveyResponseController {

    private final SurveyResponseService responseService;

    public SurveyResponseController(SurveyResponseService responseService) {
        this.responseService = responseService;
    }

    /** 提交答卷 */
    @PostMapping
    public Long submit(@PathVariable Long surveyId, @RequestBody SubmitResponseRequest req) {
        return responseService.submit(surveyId, req);
    }
}
