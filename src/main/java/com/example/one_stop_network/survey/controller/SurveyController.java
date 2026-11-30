package com.example.one_stop_network.survey.controller;

import com.example.one_stop_network.survey.dto.SurveyRequest;
import com.example.one_stop_network.survey.dto.SurveyView;
import com.example.one_stop_network.survey.service.SurveyService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 问卷管理接口（模块三 5.1/5.2 大框架）。
 * 权限：问卷仅创建者与管理员可见，服务层统一管控。
 */
@RestController
@RequestMapping("/api/surveys")
public class SurveyController {

    private final SurveyService surveyService;

    public SurveyController(SurveyService surveyService) {
        this.surveyService = surveyService;
    }

    /** 问卷列表（仅创建者与管理员可见） */
    @GetMapping
    public List<SurveyView> list() {
        return surveyService.list();
    }

    /** 问卷详情（含题目列表，可用于预览） */
    @GetMapping("/{id}")
    public SurveyView detail(@PathVariable Long id) {
        return surveyService.get(id);
    }

    /** 创建问卷（题目整体提交，sortOrder 由前端拖拽后顺序决定） */
    @PostMapping
    public SurveyView create(@RequestBody SurveyRequest req) {
        return surveyService.create(req);
    }

    /** 编辑问卷（仅草稿；整体替换题目，支持拖拽调整顺序） */
    @PutMapping("/{id}")
    public SurveyView update(@PathVariable Long id, @RequestBody SurveyRequest req) {
        return surveyService.update(id, req);
    }

    /** 发布问卷（发布前自动校验必填项） */
    @PostMapping("/{id}/publish")
    public void publish(@PathVariable Long id) {
        surveyService.publish(id);
    }

    /** 物理删除问卷（答卷同步清除） */
    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        surveyService.delete(id);
    }
}
