package com.example.one_stop_network.survey.repository;

import com.example.one_stop_network.survey.entity.Survey;
import com.example.one_stop_network.survey.enums.SurveyStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface SurveyRepository extends JpaRepository<Survey, Long> {

    /** 创建者可见列表 */
    List<Survey> findByCreatorIdOrderByIdDesc(Long creatorId);

    /** 全部列表（管理员） */
    List<Survey> findAllByOrderByIdDesc();

    /** 正在接收答卷的问卷（学生端可填写列表） */
    List<Survey> findByStatusOrderByIdDesc(SurveyStatus status);

    /** 到达截止时间、仍在接收答卷的问卷（定时自动关闭） */
    List<Survey> findByStatusAndDeadlineBefore(SurveyStatus status, Instant now);
}
