package com.example.one_stop_network.survey.repository;

import com.example.one_stop_network.survey.entity.SurveyAnswer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface SurveyAnswerRepository extends JpaRepository<SurveyAnswer, Long> {

    List<SurveyAnswer> findByResponseId(Long responseId);

    /** 统计用：某题的全部答案 */
    List<SurveyAnswer> findByQuestionIdIn(Collection<Long> questionIds);

    void deleteByResponseIdIn(Collection<Long> responseIds);
}
