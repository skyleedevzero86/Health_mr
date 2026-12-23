package com.sleekydz86.support.survey.repository;

import com.sleekydz86.support.survey.entity.SurveyChoiceEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Modifying;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SurveyChoiceRepository extends JpaRepository<SurveyChoiceEntity, Long> {

    @Query("SELECT c FROM SurveyChoice c WHERE c.questionId IN :questionIds AND c.inttCd = :inttCd ORDER BY c.sortNo")
    List<SurveyChoiceEntity> findByQuestions(@Param("questionIds") Collection<Long> questionIds, @Param("inttCd") String inttCd);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM SurveyChoice c WHERE c.questionId IN :questionIds AND c.inttCd = :inttCd")
    void deleteByQuestions(@Param("questionIds") Collection<Long> questionIds, @Param("inttCd") String inttCd);
}
