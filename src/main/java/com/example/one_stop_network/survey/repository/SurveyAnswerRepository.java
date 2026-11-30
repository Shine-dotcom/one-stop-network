package com.example.one_stop_network.survey.repository;

import com.example.one_stop_network.survey.entity.SurveyAnswer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface SurveyAnswerRepository extends JpaRepository<SurveyAnswer, Long> {

    List<SurveyAnswer> findByResponseId(Long responseId);

    List<SurveyAnswer> findByResponseIdIn(Collection<Long> responseIds);

    /** 统计用：某题的全部答案。 */
    List<SurveyAnswer> findByQuestionIdIn(Collection<Long> questionIds);

    /** 编辑问卷时判断题目是否已有作答，已有作答的题目不允许删除。 */
    boolean existsByQuestionId(Long questionId);

    void deleteByResponseIdIn(Collection<Long> responseIds);
}
