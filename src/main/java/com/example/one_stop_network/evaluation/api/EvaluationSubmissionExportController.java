package com.example.one_stop_network.evaluation.api;

import com.example.one_stop_network.evaluation.export.EvaluationSubmissionExportService;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.evaluation.submission.EvaluationSubmissionService;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/evaluation/submissions")
public class EvaluationSubmissionExportController {
    private final EvaluationAccess access;
    private final EvaluationSubmissionService service;
    private final EvaluationSubmissionExportService exportService;
    public EvaluationSubmissionExportController(EvaluationAccess access,EvaluationSubmissionService service,
            EvaluationSubmissionExportService exportService) {
        this.access=access;this.service=service;this.exportService=exportService;
    }

    /** 兼容旧版直接下载的 CSV；新前端使用 /exports 生成带水印元数据的 Excel。 */
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@RequestParam Long periodId) {
        access.requireSubmissionListExport();
        var rows=service.listSubmissions(periodId);
        StringBuilder csv=new StringBuilder("\ufeff申报ID,学生ID,周期ID,类别,标题,说明,状态,人工分数,驳回原因,预设原因编码,审核人\r\n");
        for(var r:rows) {
            Object[] fields={r.getId(),r.getStudentId(),r.getPeriodId(),r.getCategory(),r.getTitle(),r.getDescription(),r.getStatus(),r.getApprovedScore(),r.getRejectionReason(),r.getRejectionReasonCodes(),r.getReviewerName()};
            appendRow(csv,fields);
        }
        exportService.recordLegacyExport("SUBMISSION_LIST_CSV", "周期ID=" + periodId,
                "申报ID、学生ID、类别、标题、说明、状态、分数、驳回原因、审核人", rows.size(), "submissions.csv");
        return csvResponse(csv,"submissions.csv");
    }

    /** 流转日志导出：管理员/审核人按周期导出，学生端不提供导出入口。 */
    @GetMapping("/transitions/export")
    public ResponseEntity<byte[]> exportTransitions(@RequestParam Long periodId) {
        access.requireSubmissionListExport();
        StringBuilder csv=new StringBuilder("\ufeff日志ID,申报ID,学生ID,周期ID,操作类型,变更前状态,变更后状态,操作人账号,操作人姓名,操作人角色,预设原因编码,理由,备注,操作时间\r\n");
        var transitions=service.transitionsForExport(periodId);
        for(var row:transitions) {
            Object[] fields={row.getId(),row.getSubmissionId(),row.getStudentId(),row.getPeriodId(),
                    row.getAction().getLabel(),
                    row.getFromStatus()==null?"":row.getFromStatus().getLabel(),
                    row.getToStatus()==null?"":row.getToStatus().getLabel(),
                    row.getActorAccount(),row.getActorName(),row.getActorRole(),
                    row.getReasonCodes(),row.getReason(),row.getRemark(),row.getCreatedAt()};
            appendRow(csv,fields);
        }
        exportService.recordLegacyExport("TRANSITION_LIST_CSV", "周期ID=" + periodId,
                "日志ID、申报ID、学生ID、操作类型、前后状态、操作人、理由、备注、时间",
                transitions.size(), "submission-transitions.csv");
        return csvResponse(csv,"submission-transitions.csv");
    }

    private static void appendRow(StringBuilder csv,Object[] fields) {
        for(int i=0;i<fields.length;i++) { if(i>0) csv.append(','); csv.append(cell(fields[i])); } csv.append("\r\n");
    }

    private static ResponseEntity<byte[]> csvResponse(StringBuilder csv,String filename) {
        return ResponseEntity.ok().contentType(new MediaType("text","csv",StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+filename+"\"")
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String cell(Object value) {
        String s=value==null?"":value.toString();
        if(value instanceof String && !s.isEmpty() && "=+-@\t\r\n".indexOf(s.charAt(0))>=0) s="'"+s;
        return "\""+s.replace("\"","\"\"")+"\"";
    }
}
