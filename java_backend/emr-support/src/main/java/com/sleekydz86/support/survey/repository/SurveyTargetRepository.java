package com.sleekydz86.support.survey.repository;

import com.sleekydz86.support.survey.entity.SurveyTargetEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SurveyTargetRepository extends JpaRepository<SurveyTargetEntity, Long> {

    @Query("SELECT t FROM SurveyTarget t WHERE t.targetId = :targetId AND t.inttCd = :inttCd")
    Optional<SurveyTargetEntity> findOwned(@Param("targetId") Long targetId, @Param("inttCd") String inttCd);

    @Query("SELECT t FROM SurveyTarget t WHERE t.surveyId = :surveyId AND t.inttCd = :inttCd "
            + "AND (:status IS NULL OR t.status = :status) ORDER BY t.targetId")
    Page<SurveyTargetEntity> search(@Param("surveyId") Long surveyId, @Param("inttCd") String inttCd,
                                    @Param("status") String status, Pageable pageable);

    @Query("SELECT t.targetRef FROM SurveyTarget t WHERE t.surveyId = :surveyId AND t.inttCd = :inttCd")
    List<Long> findRefs(@Param("surveyId") Long surveyId, @Param("inttCd") String inttCd);

    @Query("SELECT t.status, COUNT(t) FROM SurveyTarget t WHERE t.surveyId = :surveyId AND t.inttCd = :inttCd GROUP BY t.status")
    List<Object[]> countByStatus(@Param("surveyId") Long surveyId, @Param("inttCd") String inttCd);

    @Query("SELECT t.surveyId, t.status, COUNT(t) FROM SurveyTarget t WHERE t.surveyId IN :surveyIds AND t.inttCd = :inttCd "
            + "GROUP BY t.surveyId, t.status")
    List<Object[]> countByStatusIn(@Param("surveyIds") Collection<Long> surveyIds, @Param("inttCd") String inttCd);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE SurveyTarget t SET t.assigneeUserId = :assignee WHERE t.surveyId = :surveyId "
            + "AND t.targetId IN :targetIds AND t.inttCd = :inttCd AND t.status = 'PENDING'")
    int assignPending(@Param("surveyId") Long surveyId, @Param("targetIds") Collection<Long> targetIds,
                      @Param("inttCd") String inttCd, @Param("assignee") Long assignee);

    @Query("SELECT t FROM SurveyTarget t, Survey s WHERE s.surveyId = t.surveyId AND t.inttCd = :inttCd AND s.inttCd = :inttCd "
            + "AND s.status = 'OPEN' AND s.startDate <= :today AND s.endDate >= :today AND t.status = 'PENDING' "
            + "AND ((s.surveyType = 'PATIENT' AND t.assigneeUserId = :userId) "
            + "OR (s.surveyType = 'STAFF' AND t.targetRef = :userId)) ORDER BY t.targetId")
    Page<SurveyTargetEntity> findPendingFor(@Param("userId") Long userId, @Param("inttCd") String inttCd,
                                            @Param("today") LocalDate today, Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE SurveyTarget t SET t.status = :to, t.answeredAt = :now "
            + "WHERE t.targetId = :targetId AND t.inttCd = :inttCd AND t.status = 'PENDING' "
            + "AND (:assignee IS NULL OR t.assigneeUserId = :assignee)")
    int finish(@Param("targetId") Long targetId, @Param("inttCd") String inttCd,
               @Param("to") String to, @Param("now") LocalDateTime now, @Param("assignee") Long assignee);
}
