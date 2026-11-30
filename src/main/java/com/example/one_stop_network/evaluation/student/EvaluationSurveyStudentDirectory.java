package com.example.one_stop_network.evaluation.student;

import com.example.one_stop_network.evaluation.domain.EvaluationStudent;
import com.example.one_stop_network.evaluation.repository.EvaluationStudentRepository;
import com.example.one_stop_network.survey.student.SurveyStudentDirectory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * 问卷模块的学号身份适配：以学生库（综测学生档案）为准。
 *
 * <p>被移出名单（rosterActive=false）的账号等同于「不在学生库中」，
 * 毕业冻结的账号即使有档案也不能填报。</p>
 */
@Service
public class EvaluationSurveyStudentDirectory implements SurveyStudentDirectory {

    private final EvaluationStudentRepository students;

    public EvaluationSurveyStudentDirectory(EvaluationStudentRepository students) {
        this.students = students;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StudentIdentity> findByUserId(Long userId) {
        if (userId == null) return Optional.empty();
        Optional<EvaluationStudent> found = students.findByUserId(userId);
        if (found.isEmpty()) return Optional.empty();
        EvaluationStudent s = found.get();
        if (s.getStudentNumber() == null || s.getStudentNumber().isBlank()) return Optional.empty();
        return Optional.of(new StudentIdentity(
                s.getStudentNumber(),
                s.getClassName(),
                s.isRosterActive(),
                s.isGraduatedFrozen()));
    }
}
