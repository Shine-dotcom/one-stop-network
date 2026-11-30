package com.example.one_stop_network.evaluation.calculation;

import com.example.one_stop_network.evaluation.domain.EvaluationNotification;
import com.example.one_stop_network.evaluation.domain.EvaluationPeriod;
import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.repository.EvaluationNotificationRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationPeriodRepository;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 综测计算完成后给班级学生发站内通知，提醒查看成绩单。
 * 通知按（周期, 用户, 类型）唯一：重复重算只更新内容，不刷屏；分数变化时重新标为未读。
 */
@Component
public class ScoreReadyNotifier {
    public static final String KIND_SCORE_READY = "SCORE_READY";
    private static final Logger log = LoggerFactory.getLogger(ScoreReadyNotifier.class);

    private final EvaluationPeriodRepository periods;
    private final EvaluationStudentRepository students;
    private final EvaluationNotificationRepository notifications;

    public ScoreReadyNotifier(EvaluationPeriodRepository periods, EvaluationStudentRepository students,
                              EvaluationNotificationRepository notifications) {
        this.periods = periods;
        this.students = students;
        this.notifications = notifications;
    }

    /**
     * @param scope     本次计算的学年 / 班级
     * @param results   本次生成的成绩快照
     * @param onlyThese 仅通知这些学生（null 表示全班），用于局部重算
     */
    public void notifyScoreReady(CalculationSource.Scope scope, List<ScoreSnapshot> results, Set<Long> onlyThese) {
        if (results == null || results.isEmpty()) return;
        List<EvaluationPeriod> matched = periods.findByAcademicYearAndClassNameOrderByIdAsc(
                scope.academicYear(), scope.classCode());
        if (matched.isEmpty()) return;
        EvaluationPeriod period = matched.get(0);

        Map<Long, EvaluationStudent> byStudentId = new HashMap<>();
        for (EvaluationStudent student : students.findByClassName(scope.classCode())) {
            if (student.getUserId() != null) byStudentId.put(student.getId(), student);
        }

        int participating = (int) results.stream().filter(ScoreSnapshot::isParticipating).count();
        Instant now = Instant.now();
        for (ScoreSnapshot score : results) {
            EvaluationStudent student = byStudentId.get(score.studentId);
            if (student == null) continue;
            if (onlyThese != null && !onlyThese.contains(score.studentId)) continue;
            if (!score.isParticipating()) continue;

            String total = score.total == null ? "—" : score.total.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
            String rank = score.classRank <= 0 ? "—" : String.valueOf(score.classRank);
            String content = "「" + scope.academicYear() + " · " + scope.classCode() + "」综测成绩已生成：总分 "
                    + total + " 分，班级第 " + rank + " / " + participating + "。点击查看并领取成绩单。";
            upsert(period.getId(), student.getUserId(), content, now);
        }
    }

    private void upsert(Long periodId, Long userId, String content, Instant now) {
        var existing = notifications.findByPeriodIdAndUserIdAndKind(periodId, userId, KIND_SCORE_READY);
        if (existing.isEmpty()) {
            EvaluationNotification n = new EvaluationNotification();
            n.setPeriodId(periodId);
            n.setUserId(userId);
            n.setKind(KIND_SCORE_READY);
            n.setTitle("综测成绩已生成");
            n.setContent(content);
            n.setCreatedAt(now);
            notifications.save(n);
            return;
        }
        EvaluationNotification n = existing.get();
        if (content.equals(n.getContent())) return;
        n.setContent(content);
        n.setReadAt(null);
        notifications.save(n);
    }
}
