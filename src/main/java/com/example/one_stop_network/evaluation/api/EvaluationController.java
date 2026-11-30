package com.example.one_stop_network.evaluation.api;

import com.example.one_stop_network.evaluation.domain.*;
import com.example.one_stop_network.evaluation.submission.EvaluationPeriodService;
import com.example.one_stop_network.evaluation.submission.EvaluationSubmissionService;
import com.example.one_stop_network.evaluation.submission.EvaluationSubmissionService.*;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/evaluation")
public class EvaluationController {
    private final EvaluationSubmissionService service;
    private final EvaluationPeriodService periodService;
    public EvaluationController(EvaluationSubmissionService service, EvaluationPeriodService periodService) {
        this.service = service;
        this.periodService = periodService;
    }

    @GetMapping("/students") public List<EvaluationStudent> students() { return service.listStudents(); }
    @PostMapping("/students") public EvaluationStudent createStudent(@RequestBody StudentInput input) { return service.saveStudent(null,input); }
    @PutMapping("/students/{id}") public EvaluationStudent updateStudent(@PathVariable Long id,@RequestBody StudentInput input) { return service.saveStudent(id,input); }

    @GetMapping("/periods") public List<EvaluationPeriod> periods() { return periodService.listPeriods(); }
    @GetMapping("/periods/classes") public List<String> periodClasses() { return periodService.listClasses(); }
    @PostMapping("/periods") public EvaluationPeriod createPeriod(@RequestBody EvaluationPeriodService.PeriodInput input) { return periodService.savePeriod(null,input); }
    @PostMapping("/periods/school-wide") public List<EvaluationPeriod> createSchoolWide(@RequestBody EvaluationPeriodService.SchoolWideInput input) { return periodService.createSchoolWide(input); }
    @PutMapping("/periods/{id}") public EvaluationPeriod updatePeriod(@PathVariable Long id,@RequestBody EvaluationPeriodService.PeriodInput input) { return periodService.savePeriod(id,input); }
    @PostMapping("/periods/{id}/open") public EvaluationPeriod openPeriod(@PathVariable Long id) { return periodService.open(id); }
    @PostMapping("/periods/{id}/close") public EvaluationPeriod closePeriod(@PathVariable Long id) { return periodService.close(id); }
    @PostMapping("/periods/{id}/extend") public EvaluationPeriod extendPeriod(@PathVariable Long id,@RequestBody Map<String,Instant> body) {
        return periodService.extend(id, body == null ? null : body.get("closeAt"));
    }
    @DeleteMapping("/periods/{id}/schedule/open") public EvaluationPeriod cancelScheduledOpen(@PathVariable Long id) { return periodService.cancelScheduledOpen(id); }
    @PostMapping("/periods/{id}/archive") public EvaluationPeriod archive(@PathVariable Long id) { return periodService.archive(id); }
    @GetMapping("/periods/{id}/audit") public List<EvaluationAudit> periodAudit(@PathVariable Long id) { return periodService.auditTrail(id); }

    @GetMapping("/notifications") public List<EvaluationNotification> notifications() { return periodService.myNotifications(); }
    @GetMapping("/notifications/unread-count") public Map<String,Long> unreadCount() { return Map.of("count", periodService.unreadNotificationCount()); }
    @PostMapping("/notifications/{id}/read") public EvaluationNotification readNotification(@PathVariable Long id) { return periodService.markNotificationRead(id); }
    @PostMapping("/notifications/read-all") public void readAllNotifications() { periodService.markAllNotificationsRead(); }

    @GetMapping("/submissions") public List<EvaluationSubmission> submissions(@RequestParam Long periodId) { return service.listSubmissions(periodId); }
    /** 提交前软提醒：只返回同类别/同事项的已有申报，不拦截提交。 */
    @GetMapping("/submissions/duplicate-hint")
    public DuplicateHint duplicateHint(@RequestParam Long studentId, @RequestParam Long periodId,
            @RequestParam EvaluationCategory category, @RequestParam(required = false) String title,
            @RequestParam(required = false) Long excludeId) {
        return service.duplicateHint(studentId, periodId, category, title, excludeId);
    }
    @GetMapping("/submissions/{id}") public EvaluationSubmission submission(@PathVariable Long id) { return service.requireReadableSubmission(id); }
    @PostMapping("/submissions") public EvaluationSubmission create(@RequestBody SubmissionInput input) { return service.saveSubmission(null,input); }
    @PutMapping("/submissions/{id}") public EvaluationSubmission update(@PathVariable Long id,@RequestBody SubmissionInput input) { return service.saveSubmission(id,input); }
    @PutMapping("/submissions/{id}/review") public EvaluationSubmission review(@PathVariable Long id,@RequestBody ReviewInput input) { return service.review(id,input); }
    @PostMapping("/submissions/batch-review") public List<EvaluationSubmission> batch(@RequestBody BatchReviewInput input) { return service.batchReview(input); }
    @DeleteMapping("/submissions/{id}") public void delete(@PathVariable Long id) { service.delete(id); }
    @GetMapping("/submissions/{id}/audit") public List<EvaluationAudit> audit(@PathVariable Long id) { return service.auditTrail(id); }
}
