package com.example.one_stop_network.survey.repository;

import com.example.one_stop_network.survey.entity.SurveyResponseLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SurveyResponseLogRepository extends JpaRepository<SurveyResponseLog, Long> {

    /** 某份问卷的全部日志，按时间正序（撤回与重填前后相接） */
    List<SurveyResponseLog> findBySurveyIdOrderByCreatedAtAscIdAsc(Long surveyId);

    /** 某份答卷的全部日志，按时间正序 */
    List<SurveyResponseLog> findByResponseIdOrderByCreatedAtAscIdAsc(Long responseId);

    /** 问卷物理删除时同步清除日志 */
    void deleteBySurveyId(Long surveyId);
}
