package com.sleekydz86.support.survey.repository;

import com.sleekydz86.support.survey.entity.SurveyEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SurveyRepository extends JpaRepository<SurveyEntity, Long> {

    @Query("SELECT s FROM Survey s WHERE s.surveyId = :surveyId AND s.inttCd = :inttCd")
    Optional<SurveyEntity> findOwned(@Param("surveyId") Long surveyId, @Param("inttCd") String inttCd);

    @Query("SELECT s FROM Survey s WHERE s.surveyId IN :surveyIds AND s.inttCd = :inttCd")
    List<SurveyEntity> findAllOwned(@Param("surveyIds") Collection<Long> surveyIds, @Param("inttCd") String inttCd);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Survey s WHERE s.surveyId = :surveyId AND s.inttCd = :inttCd")
    Optional<SurveyEntity> lockOwned(@Param("surveyId") Long surveyId, @Param("inttCd") String inttCd);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT s FROM Survey s WHERE s.surveyId = :surveyId AND s.inttCd = :inttCd")
    Optional<SurveyEntity> lockForAnswer(@Param("surveyId") Long surveyId, @Param("inttCd") String inttCd);

    @Query("SELECT s FROM Survey s WHERE s.inttCd = :inttCd AND (:type IS NULL OR s.surveyType = :type) "
            + "AND (:status IS NULL OR s.status = :status) ORDER BY s.surveyId DESC")
    Page<SurveyEntity> search(@Param("inttCd") String inttCd, @Param("type") String type,
                              @Param("status") String status, Pageable pageable);
}
