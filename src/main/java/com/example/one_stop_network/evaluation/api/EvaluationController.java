package com.example.one_stop_network.evaluation.api;

import com.example.one_stop_network.evaluation.domain.*;
import com.example.one_stop_network.evaluation.submission.EvaluationSubmissionService;
import com.example.one_stop_network.evaluation.submission.EvaluationSubmissionService.*;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/evaluation")
public class EvaluationController {
    private final EvaluationSubmissionService service;
    public EvaluationController(EvaluationSubmissionService service) { this.service=service; }
    @GetMapping("/students") public List<EvaluationStudent> students() { return service.listStudents(); }
    @PostMapping("/students") public EvaluationStudent createStudent(@RequestBody StudentInput input) { return service.saveStudent(null,input); }
    @PutMapping("/students/{id}") public EvaluationStudent updateStudent(@PathVariable Long id,@RequestBody StudentInput input) { return service.saveStudent(id,input); }
    @GetMapping("/periods") public List<EvaluationPeriod> periods() { return service.listPeriods(); }
    @PostMapping("/periods") public EvaluationPeriod createPeriod(@RequestBody PeriodInput input) { return service.savePeriod(null,input); }
    @PutMapping("/periods/{id}") public EvaluationPeriod updatePeriod(@PathVariable Long id,@RequestBody PeriodInput input) { return service.savePeriod(id,input); }
    @PostMapping("/periods/{id}/archive") public EvaluationPeriod archive(@PathVariable Long id) { return service.archive(id); }
    @GetMapping("/submissions") public List<EvaluationSubmission> submissions(@RequestParam Long periodId) { return service.listSubmissions(periodId); }
    @GetMapping("/submissions/{id}") public EvaluationSubmission submission(@PathVariable Long id) { return service.requireReadableSubmission(id); }
    @PostMapping("/submissions") public EvaluationSubmission create(@RequestBody SubmissionInput input) { return service.saveSubmission(null,input); }
    @PutMapping("/submissions/{id}") public EvaluationSubmission update(@PathVariable Long id,@RequestBody SubmissionInput input) { return service.saveSubmission(id,input); }
    @PutMapping("/submissions/{id}/review") public EvaluationSubmission review(@PathVariable Long id,@RequestBody ReviewInput input) { return service.review(id,input); }
    @PostMapping("/submissions/batch-review") public List<EvaluationSubmission> batch(@RequestBody BatchReviewInput input) { return service.batchReview(input); }
    @DeleteMapping("/submissions/{id}") public void delete(@PathVariable Long id) { service.delete(id); }
    @GetMapping("/submissions/{id}/audit") public List<EvaluationAudit> audit(@PathVariable Long id) { return service.auditTrail(id); }
}
