package com.example.one_stop_network.survey.repository;

import com.example.one_stop_network.survey.entity.SurveyFile;
import com.example.one_stop_network.survey.enums.SurveyFileStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SurveyFileRepository extends JpaRepository<SurveyFile, Long> {

    Optional<SurveyFile> findByIdAndUploaderId(Long id, Long uploaderId);

    List<SurveyFile> findByUploaderIdAndQuestionIdOrderByIdAsc(Long uploaderId, Long questionId);

    long countByUploaderIdAndQuestionIdAndStatusNot(Long uploaderId, Long questionId, SurveyFileStatus status);

    List<SurveyFile> findByIdInAndSurveyId(Collection<Long> ids, Long surveyId);

    void deleteBySurveyId(Long surveyId);

    @Modifying
    @Query("update SurveyFile f set f.status = :to, f.failureReason = :reason, f.content = null, f.size = 0 "
            + "where f.status = :from and f.createdAt < :before")
    int failStale(@Param("from") SurveyFileStatus from, @Param("to") SurveyFileStatus to,
                  @Param("before") Instant before, @Param("reason") String reason);
}
