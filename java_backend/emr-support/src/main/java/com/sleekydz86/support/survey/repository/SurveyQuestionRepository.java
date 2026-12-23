package com.sleekydz86.support.survey.repository;

import com.sleekydz86.support.survey.entity.SurveyQuestionEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Modifying;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SurveyQuestionRepository extends JpaRepository<SurveyQuestionEntity, Long> {

    @Query("SELECT q FROM SurveyQuestion q WHERE q.surveyId = :surveyId AND q.inttCd = :inttCd ORDER BY q.sortNo")
    List<SurveyQuestionEntity> findBySurvey(@Param("surveyId") Long surveyId, @Param("inttCd") String inttCd);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM SurveyQuestion q WHERE q.surveyId = :surveyId AND q.inttCd = :inttCd")
    void deleteBySurvey(@Param("surveyId") Long surveyId, @Param("inttCd") String inttCd);
}
