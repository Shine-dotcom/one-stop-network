package com.example.one_stop_network.evaluation.roster;

import com.example.one_stop_network.evaluation.domain.EvaluationSubmission;
import com.example.one_stop_network.evaluation.domain.ReviewStatus;
import com.example.one_stop_network.evaluation.repository.EvaluationSubmissionRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 导入撤销前的冲突检查：被导入账号一旦有业务数据（申报、审核、计算），撤销会留下“孤儿数据”，
 * 这里统一给出可读的阻断原因。规则约定为：只要存在未被软删除的申报就阻断，
 * 管理员需先处理申报（撤回/删除）后再撤销。
 */
@Component
public class ImportRollbackGuard {

    private final EvaluationSubmissionRepository submissions;

    public ImportRollbackGuard(EvaluationSubmissionRepository submissions) {
        this.submissions = submissions;
    }

    /**
     * @param studentIds  撤销将影响的学生档案 ID
     * @param studentLabel 学生档案 ID → “学号 姓名” 展示文案
     * @return 阻断原因；为空表示可以撤销
     */
    public String studentBlockers(Set<Long> studentIds, Function<Long, String> studentLabel) {
        if (studentIds == null || studentIds.isEmpty()) return null;
        Map<Long, List<EvaluationSubmission>> byStudent = submissions.findAllActive().stream()
                .filter(row -> !row.isDeleted())
                .filter(row -> studentIds.contains(row.getStudentId()))
                .collect(Collectors.groupingBy(EvaluationSubmission::getStudentId));
        if (byStudent.isEmpty()) return null;
        List<String> details = byStudent.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> {
                    String label = studentLabel.apply(entry.getKey());
                    long pending = entry.getValue().stream()
                            .filter(row -> row.getStatus() == ReviewStatus.PENDING
                                    || row.getStatus() == ReviewStatus.IN_REVIEW)
                            .count();
                    return (label == null ? "学生#" + entry.getKey() : label) + "（" + entry.getValue().size()
                            + " 条申报" + (pending > 0 ? "，含待审/审核中 " + pending + " 条" : "") + "）";
                })
                .toList();
        return "以下学生已有申报或审核数据，不能撤销该批次导入：" + String.join("、", details)
                + "。请先撤回或删除相关申报后再撤销。";
    }
}
