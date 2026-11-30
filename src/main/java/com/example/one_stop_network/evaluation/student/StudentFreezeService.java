package com.example.one_stop_network.evaluation.student;

import com.example.one_stop_network.common.exception.BizException;
import com.example.one_stop_network.evaluation.audit.AuditEntry;
import com.example.one_stop_network.evaluation.audit.AuditOperation;
import com.example.one_stop_network.evaluation.audit.AuditSnapshots;
import com.example.one_stop_network.evaluation.audit.EvaluationAuditService;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.domain.EvaluationSubmission;
import com.example.one_stop_network.evaluation.domain.EvaluationPeriod;
import com.example.one_stop_network.evaluation.repository.EvaluationPeriodRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationSubmissionRepository;
import com.example.one_stop_network.evaluation.security.EvaluationAccess;
import com.example.one_stop_network.evaluation.submission.EvaluationChangedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

/**
 * 学生账号冻结 / 解冻。
 *
 * <p>冻结即“已冻结”账号：登录响应会带冻结标识，所有新的申报、材料上传、撤回在服务端被拦截；
 * 冻结前已提交、处于待审核/审核中的条目保持原状态，由审核环节继续处理，历史通过结果可查。
 * 冻结与解冻（延期毕业、复学等）都必须留下审计日志，解冻还必须填写原因。</p>
 */
@Service
public class StudentFreezeService {

    private final EvaluationStudentRepository students;
    private final EvaluationSubmissionRepository submissions;
    private final EvaluationPeriodRepository periods;
    private final EvaluationAccess access;
    private final EvaluationAuditService auditLog;
    private final ApplicationEventPublisher events;

    public StudentFreezeService(EvaluationStudentRepository students,
                                EvaluationSubmissionRepository submissions,
                                EvaluationPeriodRepository periods,
                                EvaluationAccess access,
                                EvaluationAuditService auditLog,
                                ApplicationEventPublisher events) {
        this.students = students;
        this.submissions = submissions;
        this.periods = periods;
        this.access = access;
        this.auditLog = auditLog;
        this.events = events;
    }

    public record FreezeInput(String reason) {}

    /** 毕业冻结：立即生效，无需等待下一轮计算；在途申报保留并继续审核。 */
    @Transactional
    public EvaluationStudent freeze(Long id, String reason) {
        access.requireAdmin();
        EvaluationStudent s = student(id);
        if (s.isGraduatedFrozen()) throw BizException.conflict("学生账号已处于冻结状态");
        String note = normalize(reason);
        if (note == null) note = "毕业冻结";
        if (note.length() > 500) throw BizException.badRequest("冻结原因不能超过 500 字");

        LinkedHashMap<String, String> before = AuditSnapshots.student(s);
        long inFlight = inFlightCount(s.getId());
        s.setGraduatedFrozen(true);
        s.setFrozenAt(Instant.now());
        s.setFrozenReason(note);
        students.save(s);
        LinkedHashMap<String, String> after = AuditSnapshots.student(s);

        auditLog.record(AuditEntry.of(AuditOperation.STUDENT_FROZEN)
                .object(com.example.one_stop_network.evaluation.audit.AuditObjectType.STUDENT, s.getId())
                .student(s.getId())
                .before(AuditSnapshots.json(before))
                .after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason(note)
                .remark("账号已冻结，无法申报；冻结前在途申报 " + inFlight
                        + " 条保留，由审核环节按既有流程处理完毕，历史通过结果继续可查"));
        publishChanged(s, "毕业冻结，排除后续计算");
        return s;
    }

    /** 管理员手动解冻（延期毕业、复学等），原因必填；解冻后申报资格立即恢复。 */
    @Transactional
    public EvaluationStudent unfreeze(Long id, String reason) {
        access.requireAdmin();
        EvaluationStudent s = student(id);
        if (!s.isGraduatedFrozen()) throw BizException.conflict("学生账号当前未冻结");
        String note = normalize(reason);
        if (note == null) throw BizException.badRequest("解冻必须填写原因");
        if (note.length() > 500) throw BizException.badRequest("解冻原因不能超过 500 字");

        LinkedHashMap<String, String> before = AuditSnapshots.student(s);
        s.setGraduatedFrozen(false);
        s.setFrozenAt(null);
        s.setFrozenReason(null);
        students.save(s);
        LinkedHashMap<String, String> after = AuditSnapshots.student(s);

        auditLog.record(AuditEntry.of(AuditOperation.STUDENT_UNFROZEN)
                .object(com.example.one_stop_network.evaluation.audit.AuditObjectType.STUDENT, s.getId())
                .student(s.getId())
                .before(AuditSnapshots.json(before))
                .after(AuditSnapshots.json(after))
                .changes(AuditSnapshots.diff(before, after))
                .reason(note)
                .remark("账号已解冻，申报资格恢复；可重新发起申报，恢复后自动纳入后续计算"));
        publishChanged(s, "解冻恢复参评与申报资格");
        return s;
    }

    /**
     * 冻结期间仍允许查看历史：这里只提供状态读取给管理端，学生端通过登录态与申报列表获取。
     */
    @Transactional(readOnly = true)
    public EvaluationStudent status(Long id) {
        var s = student(id);
        access.requireReadable(s.getUserId());
        return s;
    }

    private long inFlightCount(Long studentId) {
        return submissions.findAllActive().stream()
                .filter(row -> Objects.equals(row.getStudentId(), studentId))
                .filter(row -> row.getStatus() == com.example.one_stop_network.evaluation.domain.ReviewStatus.PENDING
                        || row.getStatus() == com.example.one_stop_network.evaluation.domain.ReviewStatus.IN_REVIEW)
                .count();
    }

    private void publishChanged(EvaluationStudent s, String detail) {
        List<EvaluationPeriod> matched = periods.findAll().stream()
                .filter(p -> Objects.equals(p.getClassName(), s.getClassName()) && !p.isArchived())
                .toList();
        for (EvaluationPeriod p : matched) {
            events.publishEvent(new EvaluationChangedEvent(p.getId(), s.getId(),
                    EvaluationChangedEvent.Kind.STUDENT_CHANGED));
        }
    }

    private EvaluationStudent student(Long id) {
        if (id == null) throw BizException.badRequest("学生ID不能为空");
        return students.findById(id).orElseThrow(() -> BizException.notFound("学生"));
    }

    private static String normalize(String value) {
        if (value == null) return null;
        String text = value.strip();
        return text.isEmpty() ? null : text;
    }
}
