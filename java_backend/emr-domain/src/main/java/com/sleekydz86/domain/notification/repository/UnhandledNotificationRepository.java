package com.sleekydz86.domain.notification.repository;

import com.sleekydz86.domain.notification.entity.UnhandledNotificationEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface UnhandledNotificationRepository extends JpaRepository<UnhandledNotificationEntity, Long> {

    @Query("SELECT u FROM UnhandledNotification u WHERE u.resolvedAt IS NULL AND (:inttCd IS NULL OR u.inttCd = :inttCd) "
            + "ORDER BY u.createdAt DESC, u.id DESC")
    List<UnhandledNotificationEntity> findOpen(@Param("inttCd") String inttCd, Pageable pageable);

    @Modifying
    @Query(nativeQuery = true, value = "INSERT INTO unhandled_notification "
            + "(intt_cd, reason, title, ref_type, ref_id, dedupe_key, created_at) "
            + "VALUES (:inttCd, :reason, :title, :refType, :refId, :dedupeKey, :now) "
            + "ON DUPLICATE KEY UPDATE created_at = IF(resolved_at IS NULL, created_at, VALUES(created_at)), "
            + "reason = VALUES(reason), resolved_at = NULL, resolved_by = NULL")
    int insertOrReopen(@Param("inttCd") String inttCd, @Param("reason") String reason, @Param("title") String title,
                     @Param("refType") String refType, @Param("refId") String refId,
                     @Param("dedupeKey") String dedupeKey, @Param("now") LocalDateTime now);

    @Modifying
    @Query("UPDATE UnhandledNotification u SET u.resolvedAt = :now, u.resolvedBy = :actorId "
            + "WHERE u.id = :id AND u.resolvedAt IS NULL AND (:inttCd IS NULL OR u.inttCd = :inttCd)")
    int resolve(@Param("id") Long id, @Param("inttCd") String inttCd, @Param("actorId") Long actorId, @Param("now") LocalDateTime now);

    @Modifying
    @Query("UPDATE UnhandledNotification u SET u.resolvedAt = :now "
            + "WHERE u.inttCd = :inttCd AND u.refType = :refType AND u.refId = :refId AND u.resolvedAt IS NULL")
    int closeByRef(@Param("inttCd") String inttCd, @Param("refType") String refType, @Param("refId") String refId,
                   @Param("now") LocalDateTime now);

    @Modifying
    @Query("UPDATE UnhandledNotification u SET u.resolvedAt = :now "
            + "WHERE u.inttCd = :inttCd AND u.dedupeKey = :dedupeKey AND u.resolvedAt IS NULL")
    int closeByKey(@Param("inttCd") String inttCd, @Param("dedupeKey") String dedupeKey, @Param("now") LocalDateTime now);
}
