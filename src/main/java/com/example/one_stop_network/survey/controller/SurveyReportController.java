package com.example.one_stop_network.survey.controller;

import com.example.one_stop_network.survey.dto.SurveyReportView;
import com.example.one_stop_network.survey.service.SurveyReportService;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/**
 * 问卷统计报表（5.x 结果可视化与权限）。
 *
 * <p>三个接口共用同一权限口径（仅创建者 / 管理员）与同一统计口径（仅 SUBMITTED 答卷）：</p>
 * <ul>
 *   <li>{@code GET /api/surveys/{id}/report}：报表 JSON，前端据此渲染统计面板；</li>
 *   <li>{@code GET /api/surveys/{id}/report/image}：单题图表 PNG（饼图 / 柱状图 / 直方图）；</li>
 *   <li>{@code GET /api/surveys/{id}/report/package}：图表 + 统计汇总表 ZIP。</li>
 * </ul>
 *
 * <p>页面预览图片传 {@code watermark=false&download=false}；用户点「下载」时传 true，
 * 只有 download=true 才写 EXPORTED 审计，预览不会把日志刷满。</p>
 */
@RestController
@RequestMapping("/api/surveys/{surveyId}/report")
public class SurveyReportController {

    private static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final MediaType ZIP = MediaType.parseMediaType("application/zip");

    private final SurveyReportService reportService;

    public SurveyReportController(SurveyReportService reportService) {
        this.reportService = reportService;
    }

    /** 统计报表数据 */
    @GetMapping
    public SurveyReportView report(@PathVariable Long surveyId) {
        return reportService.report(surveyId);
    }

    /**
     * 单题图表 PNG。
     *
     * @param type      PIE / BAR / HISTOGRAM，缺省按题型给默认值
     * @param binSize   直方图组距（可拖拽变量条调整）
     * @param rotate    饼图起始角度（可拖拽变量条调整）
     * @param barWidth  柱状图柱宽比例（可拖拽变量条调整）
     * @param watermark 是否加水印，下载必须为 true
     * @param download  是否按「下载」记审计
     */
    @GetMapping(value = "/image", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> image(@PathVariable Long surveyId,
                                        @RequestParam Long questionId,
                                        @RequestParam(required = false) String type,
                                        @RequestParam(required = false) Integer binSize,
                                        @RequestParam(required = false) Integer rotate,
                                        @RequestParam(required = false) Double barWidth,
                                        @RequestParam(defaultValue = "true") boolean watermark,
                                        @RequestParam(defaultValue = "true") boolean download,
                                        @RequestParam(required = false) String fileName) {
        SurveyReportService.ExportFile file = reportService.exportImage(surveyId, questionId, type,
                binSize, rotate, barWidth, watermark, download, fileName);
        return download(file, MediaType.IMAGE_PNG);
    }

    /** 导出统计报表（Excel）；fileName 为自定义文件主名，留空回退「问卷名称 + 导出时间」。 */
    @GetMapping("/statistics")
    public ResponseEntity<byte[]> statistics(@PathVariable Long surveyId,
                                             @RequestParam(required = false) String fileName) {
        return download(reportService.exportStatistics(surveyId, fileName), XLSX);
    }

    /** 导出答卷清单（Excel）；每份已提交答卷一行，逐题展开作答内容。 */
    @GetMapping("/responses")
    public ResponseEntity<byte[]> responses(@PathVariable Long surveyId,
                                            @RequestParam(required = false) String fileName) {
        return download(reportService.exportResponses(surveyId, fileName), XLSX);
    }

    /** 导出全部图表图片（ZIP）：每题一张 PNG，包内文件统一前缀并自动编号。 */
    @GetMapping("/charts")
    public ResponseEntity<byte[]> charts(@PathVariable Long surveyId,
                                         @RequestParam(required = false) String fileName) {
        return download(reportService.exportCharts(surveyId, fileName), ZIP);
    }

    /** 批量打包导出：统计报表 + 答卷清单 + 全部图表图片，包内文件统一编号。 */
    @GetMapping("/package")
    public ResponseEntity<byte[]> packageZip(@PathVariable Long surveyId,
                                             @RequestParam(required = false) String fileName) {
        return download(reportService.exportPackage(surveyId, fileName), ZIP);
    }

    private static ResponseEntity<byte[]> download(SurveyReportService.ExportFile file, MediaType mediaType) {
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(file.filename(), StandardCharsets.UTF_8)
                                .build().toString())
                .cacheControl(CacheControl.noStore())
                .body(file.content());
    }
}
