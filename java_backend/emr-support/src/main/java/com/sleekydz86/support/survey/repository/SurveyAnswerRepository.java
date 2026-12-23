package com.sleekydz86.support.survey.repository;

import com.sleekydz86.support.survey.entity.SurveyAnswerEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SurveyAnswerRepository extends JpaRepository<SurveyAnswerEntity, Long> {

    @Query("SELECT a.questionId, a.choiceNo, a.scaleValue, COUNT(a) FROM SurveyAnswer a "
            + "WHERE a.surveyId = :surveyId AND a.inttCd = :inttCd GROUP BY a.questionId, a.choiceNo, a.scaleValue")
    List<Object[]> aggregate(@Param("surveyId") Long surveyId, @Param("inttCd") String inttCd);

    @Query("SELECT a.questionId, COUNT(DISTINCT a.targetId) FROM SurveyAnswer a "
            + "WHERE a.surveyId = :surveyId AND a.inttCd = :inttCd GROUP BY a.questionId")
    List<Object[]> countRespondents(@Param("surveyId") Long surveyId, @Param("inttCd") String inttCd);
}
