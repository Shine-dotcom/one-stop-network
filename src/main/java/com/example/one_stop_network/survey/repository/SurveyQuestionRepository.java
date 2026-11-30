package com.example.one_stop_network.survey.repository;

import com.example.one_stop_network.survey.entity.SurveyQuestion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SurveyQuestionRepository extends JpaRepository<SurveyQuestion, Long> {

    List<SurveyQuestion> findBySurveyIdOrderBySortOrderAsc(Long surveyId);

    long countBySurveyId(Long surveyId);

    void deleteBySurveyId(Long surveyId);
}
