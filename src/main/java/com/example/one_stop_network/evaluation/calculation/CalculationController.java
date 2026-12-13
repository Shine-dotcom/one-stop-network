package com.example.one_stop_network.evaluation.calculation;

import com.example.one_stop_network.evaluation.export.EvaluationSubmissionExportService;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.common.exception.BizException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/evaluation/calculation")
public class CalculationController {
    private final CalculationService service;
    private final CalculationTaskService taskService;
    private final CalculationTaskRepository tasks;
    private final CalculationHeadRepository heads;
    private final EvaluationAccess access;
    private final EvaluationStudentRepository students;
    private final CalculationLogRepository logs;
    private final ScoreRevisionRepository revisions;
    private final EvaluationSubmissionExportService exportService;
    public CalculationController(CalculationService service, CalculationTaskService taskService, CalculationTaskRepository tasks,
                                 CalculationHeadRepository heads, EvaluationAccess access, EvaluationStudentRepository students,
                                 CalculationLogRepository logs, ScoreRevisionRepository revisions,
                                 EvaluationSubmissionExportService exportService) {
        this.service=service;this.taskService=taskService;this.tasks=tasks;this.heads=heads;
        this.access=access;this.students=students;this.logs=logs;this.revisions=revisions;
        this.exportService=exportService;
    }

    /** 手动重算（异步入队）。type=FULL 或 INCREMENTAL_PREVIEW；必须二次确认。 */
    @PostMapping("/recalculate")
    public Map<String,Object> recalculate(@RequestParam String academicYear,@RequestParam(required=false) String classCode,
            @RequestParam(required=false) Long studentId,@RequestParam(required=false,defaultValue="FULL") String type,
            @RequestParam(required=false,defaultValue="false") boolean confirmed,@RequestParam(required=false) String reason) {
        access.requireAdmin();
        if(!confirmed) throw BizException.badRequest("重算将覆盖当前结果，请先调用预览接口确认影响范围后带 confirmed=true 再次提交");
        CalculationTask.Type taskType;
        try { taskType=CalculationTask.Type.valueOf(type.trim().toUpperCase()); }
        catch(RuntimeException ex) { throw BizException.badRequest("type 仅支持 FULL 或 INCREMENTAL_PREVIEW"); }
        if(taskType==CalculationTask.Type.RECONSIDERATION) throw BizException.badRequest("复议重算由审核变更事件触发，不支持手动发起");
        if(studentId!=null && classCode==null) throw BizException.badRequest("学生重算必须指定班级");
        List<CalculationSource.Scope> scopes;
        if(classCode==null) {
            scopes=serviceScopes(academicYear);
            if(scopes.isEmpty()) throw BizException.badRequest("学年综测周期不存在");
        } else scopes=List.of(new CalculationSource.Scope(academicYear,classCode));
        if(studentId!=null && students.findById(studentId).filter(s->Objects.equals(s.getClassName(),classCode)).isEmpty())
            throw BizException.badRequest("学生不属于指定班级");
        Long actor=access.current().id();
        CalculationTask.Granularity granularity=studentId!=null?CalculationTask.Granularity.STUDENT:(classCode!=null?CalculationTask.Granularity.CLASS:CalculationTask.Granularity.YEAR);
        List<Map<String,Object>> created=new ArrayList<>();
        for(CalculationSource.Scope scope:scopes) {
            CalculationTask t=taskService.enqueue(scope,taskType,studentId==null?null:Set.of(studentId),granularity,
                    reason,actor,Instant.now(),true);
            created.add(taskView(t));
        }
        service.audit("MANUAL_RECALCULATE",new CalculationSource.Scope(academicYear,classCode==null?"*":classCode),null,0,
                "type="+taskType+" granularity="+granularity+" student="+studentId+" tasks="+created.size()+(reason==null?"":" reason="+reason),false,actor);
        return Map.of("status","QUEUED","tasks",created);
    }

    /** 二次确认前的预估信息：范围、预计影响人数、待审残留与风险提示。 */
    @GetMapping("/recalculate/preview")
    public Map<String,Object> preview(@RequestParam String academicYear,@RequestParam(required=false) String classCode,@RequestParam(required=false) Long studentId) {
        access.requireAdmin();
        if(studentId!=null && classCode==null) throw BizException.badRequest("学生重算必须指定班级");
        List<CalculationSource.Scope> scopes;
        if(classCode==null) {
            scopes=serviceScopes(academicYear);
            if(scopes.isEmpty()) throw BizException.badRequest("学年综测周期不存在");
        } else scopes=List.of(new CalculationSource.Scope(academicYear,classCode));
        List<Map<String,Object>> details=new ArrayList<>();
        int affected=0;
        for(CalculationSource.Scope scope:scopes) {
            List<CalculationSource.Student> roster=taskService.source().students(scope);
            long participating=roster.stream().filter(s->!s.graduatedFrozen()).count();
            long frozen=roster.size()-participating;
            affected+=studentId==null?participating:1;
            details.add(Map.of("academicYear",scope.academicYear(),"classCode",scope.classCode(),
                    "students",roster.size(),"participating",participating,"frozen",frozen,
                    "pendingRecords",source().pendingCount(scope),
                    "currentGeneration",heads.findById(CalculationRedis.scopeKey(scope)).map(h->h.generation==null?"":h.generation).orElse("")));
        }
        return Map.of("scopes",details,"affectedStudents",affected,
                "risk",studentId==null?"全量/批量重算将覆盖当前公示结果并生成新快照版本，历史版本保留可追溯"
                        :"局部重算仅更新该学生分数；INCREMENTAL_PREVIEW 不刷新名次，FULL/RECONSIDERATION 语义见文档");
    }

    @GetMapping("/tasks")
    public List<Map<String,Object>> taskList(@RequestParam(required=false) String academicYear,@RequestParam(required=false) String classCode) {
        access.requireReviewer();
        if (academicYear != null && classCode != null) access.requireClassAccess(classCode);
        List<CalculationTask> rows=(academicYear!=null&&classCode!=null)?tasks.findByAcademicYearAndClassCodeOrderByCreatedAtDescIdDesc(academicYear,classCode)
                :academicYear!=null?tasks.findTop100ByAcademicYearOrderByCreatedAtDescIdDesc(academicYear)
                :tasks.findTop100ByOrderByCreatedAtDescIdDesc();
        return rows.stream().map(this::taskView).toList();
    }

    @PostMapping("/tasks/{id}/retry")
    public Map<String,Object> retry(@PathVariable Long id) {
        access.requireAdmin();
        return taskView(taskService.retry(id));
    }

    @GetMapping("/scores")
    public List<ScoreSnapshot> scores(@RequestParam String academicYear,@RequestParam String classCode) {
        access.current();
        access.requireClassAccess(classCode);
        List<ScoreSnapshot> result=service.results(new CalculationSource.Scope(academicYear,classCode));
        if(access.reviewer()) return result;
        Long own=students.findByUserId(access.current().id()).orElseThrow(()->BizException.forbidden("未绑定学生档案")).getId();
        return result.stream().filter(s->s.studentId.equals(own)).toList();
    }
    /** 学生本人综测汇总：五项分数、总分、班级名次与班级参评人数（学生端成绩页使用）。 */
    @GetMapping("/my-summary")
    public Map<String,Object> mySummary(@RequestParam String academicYear,@RequestParam String classCode) {
        access.current();
        var scope=new CalculationSource.Scope(academicYear,classCode);
        List<ScoreSnapshot> all=service.results(scope);
        var own=students.findByUserId(access.current().id())
                .orElseThrow(()->BizException.forbidden("当前账号未绑定学生档案"));
        ScoreSnapshot mine=all.stream().filter(s->own.getId().equals(s.studentId)).findFirst()
                .orElseThrow(()->BizException.notFound("该学年综测成绩"));
        long classSize=all.stream().filter(ScoreSnapshot::isParticipating).count();
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("studentId",mine.studentId);out.put("studentNumber",mine.studentNumber);
        out.put("academicYear",mine.academicYear);out.put("classCode",mine.classCode);
        out.put("generation",mine.generation);
        out.put("moral",mine.moral);out.put("academic",mine.academic);out.put("physical",mine.physical);
        out.put("aesthetic",mine.aesthetic);out.put("labor",mine.labor);
        out.put("total",mine.total);out.put("classRank",mine.classRank);
        out.put("participating",mine.isParticipating());out.put("classSize",classSize);
        out.put("calculatedAt",mine.calculatedAt);
        // 智育拆成“考试课程分（成绩导入）+ 奖励分（审核通过申报）”，前端据此解释分数来源。
        Map<Long,java.math.BigDecimal> courseScores=source().courseScores(scope);
        java.math.BigDecimal courseBase=courseScores.getOrDefault(mine.studentId,java.math.BigDecimal.ZERO);
        out.put("academicCourseScore",courseBase);
        out.put("academicReward",mine.academic.subtract(courseBase));
        out.put("hasAcademicCourseScore",courseScores.containsKey(mine.studentId));
        return out;
    }

    @GetMapping(value="/export",produces="text/csv")
    public ResponseEntity<byte[]> export(@RequestParam String academicYear,@RequestParam String classCode) {
        access.requireExport();
        access.requireClassAccess(classCode);
        var scope=new CalculationSource.Scope(academicYear,classCode);
        List<ScoreSnapshot> result=service.results(scope);
        service.audit("EXPORT_CSV",scope,result.isEmpty()?null:result.get(0).generation,0,"rows="+result.size(),false,access.current().id());
        exportService.recordLegacyExport("SCORE_LIST_CSV","学年="+academicYear+"；班级="+classCode,
                "学生ID、学号、五项分数、总分、名次、参评标注",result.size(),"assessment-scores.csv");
        StringBuilder csv=new StringBuilder("\uFEFFstudentId,studentNumber,moral,academic,physical,aesthetic,labor,total,rank,participating\r\n");
        for(ScoreSnapshot s:result) csv.append(s.studentId).append(',').append(s.studentNumber).append(',').append(s.moral.toPlainString()).append(',').append(s.academic.toPlainString()).append(',').append(s.physical.toPlainString()).append(',').append(s.aesthetic.toPlainString()).append(',').append(s.labor.toPlainString()).append(',').append(s.total.toPlainString()).append(',').append(s.classRank).append(',').append(s.isParticipating()).append("\r\n");
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=assessment-scores.csv").contentType(new MediaType("text","csv",StandardCharsets.UTF_8)).body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }
    /** 当前进度：优先任务表状态，兼容历史批次日志。 */
    @GetMapping("/status")
    public Map<String,Object> status(@RequestParam String academicYear,@RequestParam String classCode) {
        access.requireReviewer();
        access.requireClassAccess(classCode);
        var scope=new CalculationSource.Scope(academicYear,classCode);
        String scopeKey=CalculationRedis.scopeKey(scope);
        List<CalculationTask> recent=tasks.findByAcademicYearAndClassCodeOrderByCreatedAtDescIdDesc(academicYear,classCode).stream().limit(5).toList();
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("latestTasks",recent.stream().map(this::taskView).toList());
        result.put("lastCompletedGeneration",logs.findTopByScopeKeyAndKindInOrderByCreatedAtDescIdDesc(scopeKey,List.of("COMPLETED"))
                .map(l->l.generation).orElse(null));
        result.put("pendingRecords",source().pendingCount(scope));
        return result;
    }
    @GetMapping("/notifications")
    public List<CalculationLog> notifications() {access.requireAdmin();return logs.findTop100ByAdministratorNotificationTrueAndAcknowledgedFalseOrderByCreatedAtDesc();}
    /** 复议/审核变更对照记录，公示期追溯用。 */
    @GetMapping("/revisions")
    public List<ScoreRevision> revisions(@RequestParam String academicYear,@RequestParam String classCode) {
        access.requireReviewer();
        access.requireClassAccess(classCode);
        return revisions.findTop100ByScopeKeyOrderByCreatedAtDescIdDesc(CalculationRedis.scopeKey(new CalculationSource.Scope(academicYear,classCode)));
    }

    private List<CalculationSource.Scope> serviceScopes(String academicYear) { return source().scopes(academicYear); }
    private SubmissionCalculationSource source() { return taskService.source(); }
    private Map<String,Object> taskView(CalculationTask t) {
        Map<String,Object> view=new LinkedHashMap<>();
        view.put("id",t.id);view.put("academicYear",t.academicYear);view.put("classCode",t.classCode);
        view.put("type",t.type.name());view.put("granularity",t.granularity.name());
        view.put("studentIds",t.studentIds);view.put("status",t.status.name());
        view.put("attempt",t.attempt);view.put("scheduledAt",t.scheduledAt);
        view.put("reason",t.reason);view.put("actorId",t.actorId);
        view.put("createdAt",t.createdAt);view.put("updatedAt",t.updatedAt);
        return view;
    }
}
