package com.example.one_stop_network.evaluation.api;

import com.example.one_stop_network.evaluation.export.EvaluationExportLog;
import com.example.one_stop_network.evaluation.export.EvaluationSubmissionExportService;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

/**
 * 申报清单导出：服务端生成文件 → 返回下载链接 → 追加导出审计日志。
 * 路径统一挂在 /api/evaluation/submissions 下。
 */
@RestController
@RequestMapping("/api/evaluation/submissions")
public class EvaluationExportController {

    private final EvaluationSubmissionExportService service;

    public EvaluationExportController(EvaluationSubmissionExportService service) {
        this.service = service;
    }

    /** 当前角色可导出的字段与范围说明，前端据此渲染入口和筛选条件。 */
    @GetMapping("/exports/meta")
    public EvaluationSubmissionExportService.ExportMeta meta() {
        return service.meta();
    }

    /** 创建导出文件，返回文件标识与下载链接。 */
    @PostMapping("/exports")
    public EvaluationSubmissionExportService.ExportResult create(
            @RequestBody(required = false) EvaluationSubmissionExportService.ExportRequest request) {
        return service.createSubmissionList(request);
    }

    /** 通过文件标识下载；仅导出人本人或管理员可用，过期链接返回 409。 */
    @GetMapping("/exports/{fileId}/download")
    public ResponseEntity<byte[]> download(@PathVariable String fileId) {
        var payload = service.download(fileId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(payload.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(payload.filename(), StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(payload.content());
    }

    /** 管理员检索导出留痕；按导出人账号/姓名、类型与时间范围过滤。 */
    @GetMapping("/export-logs")
    public List<EvaluationExportLog> logs(@RequestParam(required = false) String account,
                                          @RequestParam(required = false) String exportType,
                                          @RequestParam(required = false) Instant from,
                                          @RequestParam(required = false) Instant to) {
        return service.searchLogs(new EvaluationSubmissionExportService.ExportLogQuery(account, exportType, from, to));
    }
}
