package com.example.one_stop_network.evaluation.audit;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * 审计日志查询与导出接口。
 *
 * <p>仅管理员（辅导员/超管）可访问；普通审核教师、学生没有查看权限。
 * 这里只提供读与导出，不提供任何编辑、删除审计日志的入口。
 * 每次调用都会在 evaluation_audit_access_log 再写一条访问留痕。</p>
 */
@RestController
@RequestMapping("/api/evaluation/audit")
public class EvaluationAuditController {
    private final EvaluationAuditService service;

    public EvaluationAuditController(EvaluationAuditService service) {
        this.service = service;
    }

    /** 操作类型、分类、对象类型字典，前端据此渲染筛选项和中文标签。 */
    @GetMapping("/meta")
    public EvaluationAuditService.MetaView meta() {
        return service.meta();
    }

    @GetMapping("/logs")
    public EvaluationAuditService.PageResult logs(
            @RequestParam(required = false) String actor,
            @RequestParam(required = false) String operationType,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String objectType,
            @RequestParam(required = false) Long objectId,
            @RequestParam(required = false) Long submissionId,
            @RequestParam(required = false) Long periodId,
            @RequestParam(required = false) String academicYear,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false, defaultValue = "0") Integer page,
            @RequestParam(required = false, defaultValue = "20") Integer size) {
        return service.query(new EvaluationAuditService.Query(actor, operationType, category, objectType,
                objectId, submissionId, periodId, academicYear, from, to, keyword, page, size));
    }

    @GetMapping("/logs/{id}")
    public EvaluationAuditService.LogDetail detail(@PathVariable Long id) {
        return service.detail(id);
    }

    @GetMapping("/logs/export")
    public ResponseEntity<byte[]> export(
            @RequestParam(required = false) String actor,
            @RequestParam(required = false) String operationType,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String objectType,
            @RequestParam(required = false) Long objectId,
            @RequestParam(required = false) Long submissionId,
            @RequestParam(required = false) Long periodId,
            @RequestParam(required = false) String academicYear,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) String keyword) {
        var file = service.export(new EvaluationAuditService.Query(actor, operationType, category, objectType,
                objectId, submissionId, periodId, academicYear, from, to, keyword, 0, 20));
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Audit-Export-Rows", String.valueOf(file.rowCount()))
                .cacheControl(CacheControl.noStore())
                .body(file.content());
    }

    /** 按学年归档统计：条数、时间范围与最早可清理时间；不提供清理动作。 */
    @GetMapping("/archives")
    public EvaluationAuditService.ArchiveView archives() {
        return service.archives();
    }

    /** 日志访问留痕，用于核对“谁在何时检索/导出了审计日志”。 */
    @GetMapping("/access-logs")
    public EvaluationAuditService.AccessPage accessLogs(
            @RequestParam(required = false, defaultValue = "0") Integer page,
            @RequestParam(required = false, defaultValue = "20") Integer size) {
        return service.accessLogs(page, size);
    }
}
