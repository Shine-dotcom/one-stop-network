package com.example.one_stop_network.evaluation.api;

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
    public EvaluationSubmissionExportController(EvaluationAccess access,EvaluationSubmissionService service) { this.access=access;this.service=service; }
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@RequestParam Long periodId) {
        access.requireExport();
        StringBuilder csv=new StringBuilder("\ufeff申报ID,学生ID,周期ID,类别,标题,说明,状态,人工分数,审核理由\r\n");
        for(var r:service.listSubmissions(periodId)) {
            Object[] fields={r.getId(),r.getStudentId(),r.getPeriodId(),r.getCategory(),r.getTitle(),r.getDescription(),r.getStatus(),r.getApprovedScore(),r.getRejectionReason()};
            for(int i=0;i<fields.length;i++) { if(i>0) csv.append(','); csv.append(cell(fields[i])); } csv.append("\r\n");
        }
        return ResponseEntity.ok().contentType(new MediaType("text","csv",StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"submissions.csv\"")
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }
    private static String cell(Object value) {
        String s=value==null?"":value.toString();
        if(value instanceof String && !s.isEmpty() && "=+-@\t\r\n".indexOf(s.charAt(0))>=0) s="'"+s;
        return "\""+s.replace("\"","\"\"")+"\"";
    }
}
