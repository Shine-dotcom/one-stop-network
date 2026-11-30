package com.example.one_stop_network.survey.controller;

import com.example.one_stop_network.survey.dto.ReorderRequest;
import com.example.one_stop_network.survey.dto.SurveyCloseRequest;
import com.example.one_stop_network.survey.dto.SurveyDeadlineRequest;
import com.example.one_stop_network.survey.dto.SurveyRequest;
import com.example.one_stop_network.survey.dto.SurveyValidationView;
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
 * 问卷管理与编排接口（5.x 题目编排）。
 * 权限：创建者与管理员可编辑 / 排序 / 发布；已发布问卷对所有登录用户可读。
 */
@RestController
@RequestMapping("/api/surveys")
public class SurveyController {

    private final SurveyService surveyService;

    public SurveyController(SurveyService surveyService) {
        this.surveyService = surveyService;
    }

    /** 问卷列表：本人创建的（全部状态）+ 已发布的问卷 */
    @GetMapping
    public List<SurveyView> list() {
        return surveyService.list();
    }

    /** 问卷详情（含题目列表，按 sortOrder 升序，可用于预览与作答） */
    @GetMapping("/{id}")
    public SurveyView detail(@PathVariable Long id) {
        return surveyService.get(id);
    }

    /** 创建问卷（题目整体提交，sortOrder 即前端拖拽后的顺序） */
    @PostMapping
    public SurveyView create(@RequestBody SurveyRequest req) {
        return surveyService.create(req);
    }

    /** 编辑问卷（仅草稿；题目按 id 原地更新，题型不可转换） */
    @PutMapping("/{id}")
    public SurveyView update(@PathVariable Long id, @RequestBody SurveyRequest req) {
        return surveyService.update(id, req);
    }

    /**
     * 拖拽排序 / 批量上移下移：一次提交完整的题目 ID 顺序，实时保存。
     * 草稿与已发布问卷都可用；已提交答卷不回改。
     */
    @PutMapping("/{id}/questions/order")
    public SurveyView reorder(@PathVariable Long id, @RequestBody ReorderRequest req) {
        return surveyService.reorder(id, req);
    }

    /** 发布前校验（5.x.1）：逐题扫描、汇总返回，供列表展示与逐题定位 */
    @GetMapping("/{id}/validation")
    public SurveyValidationView validate(@PathVariable Long id) {
        return surveyService.validate(id);
    }

    /** 发布问卷（发布前逐题自动校验，未通过项阻断发布） */
    @PostMapping("/{id}/publish")
    public void publish(@PathVariable Long id) {
        surveyService.publish(id);
    }

    /**
     * 延长截止时间（创建者 / 管理员）。已到截止时间自动关闭的问卷会被重新开启，
     * 新截止时间对全部学生统一生效；操作写入审计日志。
     */
    @PutMapping("/{id}/deadline")
    public SurveyView extendDeadline(@PathVariable Long id, @RequestBody SurveyDeadlineRequest req) {
        return surveyService.extendDeadline(id, req);
    }

    /**
     * 提前关闭（创建者 / 管理员）：立即停止接收答卷，已提交答卷完整保留；
     * 操作写入审计日志。
     */
    @PostMapping("/{id}/close")
    public SurveyView closeEarly(@PathVariable Long id,
                                 @RequestBody(required = false) SurveyCloseRequest req) {
        return surveyService.closeEarly(id, req);
    }

    /** 物理删除问卷（答卷、答案、附件同步清除） */
    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        surveyService.delete(id);
    }
}
