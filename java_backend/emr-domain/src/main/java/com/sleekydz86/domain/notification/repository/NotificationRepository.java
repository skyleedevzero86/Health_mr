package com.sleekydz86.domain.notification.repository;

import com.sleekydz86.domain.notification.entity.NotificationEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface NotificationRepository extends JpaRepository<NotificationEntity, Long> {

    @Query("SELECT n FROM Notification n WHERE n.recipientUserId = :userId AND n.inttCd = :inttCd "
            + "AND (:type IS NULL OR n.notificationType = :type) AND (:unreadOnly = false OR n.readAt IS NULL) "
            + "ORDER BY n.createdAt DESC, n.id DESC")
    Page<NotificationEntity> search(@Param("userId") Long userId, @Param("inttCd") String inttCd,
                                    @Param("type") String type, @Param("unreadOnly") boolean unreadOnly, Pageable pageable);

    @Query("SELECT COUNT(n) FROM Notification n WHERE n.recipientUserId = :userId AND n.inttCd = :inttCd AND n.readAt IS NULL")
    long countUnread(@Param("userId") Long userId, @Param("inttCd") String inttCd);

    @Modifying
    @Query("UPDATE Notification n SET n.readAt = :now WHERE n.id = :id AND n.recipientUserId = :userId "
            + "AND n.inttCd = :inttCd AND n.readAt IS NULL")
    int markRead(@Param("id") Long id, @Param("userId") Long userId, @Param("inttCd") String inttCd, @Param("now") LocalDateTime now);

    @Modifying
    @Query("UPDATE Notification n SET n.readAt = :now WHERE n.recipientUserId = :userId AND n.inttCd = :inttCd AND n.readAt IS NULL")
    int markAllRead(@Param("userId") Long userId, @Param("inttCd") String inttCd, @Param("now") LocalDateTime now);

    @Query("SELECT COUNT(n) > 0 FROM Notification n WHERE n.id = :id AND n.recipientUserId = :userId AND n.inttCd = :inttCd")
    boolean existsOwned(@Param("id") Long id, @Param("userId") Long userId, @Param("inttCd") String inttCd);

    @Modifying
    @Query(nativeQuery = true, value = "INSERT IGNORE INTO notification "
            + "(intt_cd, recipient_user_id, notification_type, title, body, ref_type, ref_id, dedupe_key, created_at) "
            + "VALUES (:inttCd, :userId, :type, :title, :body, :refType, :refId, :dedupeKey, :createdAt)")
    int insertIgnore(@Param("inttCd") String inttCd, @Param("userId") Long userId, @Param("type") String type,
                     @Param("title") String title, @Param("body") String body, @Param("refType") String refType,
                     @Param("refId") String refId, @Param("dedupeKey") String dedupeKey, @Param("createdAt") LocalDateTime createdAt);
}
