package com.example.one_stop_network.survey.controller;

import com.example.one_stop_network.survey.dto.SurveyReportView;
import com.example.one_stop_network.survey.service.SurveyReportService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 报表接口（模块三 5.2/5.3 大框架）。
 * 权限：图表与导出仅问卷创建者与管理员可用；导出文件名支持自定义命名。
 */
@RestController
@RequestMapping("/api/surveys/{surveyId}/report")
public class SurveyReportController {

    private final SurveyReportService reportService;

    public SurveyReportController(SurveyReportService reportService) {
        this.reportService = reportService;
    }

    /** 统计报表（饼图/柱状图数据） */
    @GetMapping
    public SurveyReportView report(@PathVariable Long surveyId) {
        return reportService.report(surveyId);
    }

    /** 报表导出图片（fileName 自定义命名，默认为问卷标题） */
    @GetMapping(value = "/image", produces = MediaType.IMAGE_PNG_VALUE)
    public byte[] exportImage(@PathVariable Long surveyId,
                              @RequestParam(required = false) String fileName) {
        return reportService.exportImage(surveyId, fileName);
    }
}
