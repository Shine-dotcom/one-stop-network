package com.example.one_stop_network.survey.repository;

import com.example.one_stop_network.survey.entity.SurveyResponse;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SurveyResponseRepository extends JpaRepository<SurveyResponse, Long> {

    List<SurveyResponse> findBySurveyIdOrderByIdDesc(Long surveyId);

    /** 绑定学号问卷：一人一人的唯一性判断 */
    Optional<SurveyResponse> findBySurveyIdAndStudentNo(Long surveyId, String studentNo);

    boolean existsBySurveyIdAndRespondentId(Long surveyId, Long respondentId);

    Optional<SurveyResponse> findFirstBySurveyIdAndRespondentId(Long surveyId, Long respondentId);

    long countBySurveyId(Long surveyId);

    void deleteBySurveyId(Long surveyId);
}
