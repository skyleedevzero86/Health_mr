package com.sleekydz86.domain.message.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.domain.message.entity.MessageEntity;
import com.sleekydz86.domain.message.type.MessageStatus;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface MessageRepository extends BaseRepository<MessageEntity, Long> {

    Optional<MessageEntity> findByMessageId(Long messageId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Message m set m.status = com.sleekydz86.domain.message.type.MessageStatus.READ, m.readAt = :readAt "
            + "where m.messageId = :messageId and m.status = com.sleekydz86.domain.message.type.MessageStatus.SENT")
    int markRead(@Param("messageId") Long messageId, @Param("readAt") LocalDateTime readAt);

    List<MessageEntity> findBySender_Id(Long senderId);

    List<MessageEntity> findByReceiver_Id(Long receiverId);

    List<MessageEntity> findBySender_IdAndSenderDeletedFalse(Long senderId);

    List<MessageEntity> findByReceiver_IdAndReceiverDeletedFalse(Long receiverId);

    List<MessageEntity> findBySender_IdAndStatus(Long senderId, MessageStatus status);

    List<MessageEntity> findByReceiver_IdAndStatus(Long receiverId, MessageStatus status);

    List<MessageEntity> findBySender_IdOrReceiver_Id(Long userId1, Long userId2);

    List<MessageEntity> findByInttCdAndSentAtBetweenAndStatusNot(
            String inttCd, LocalDateTime start, LocalDateTime end, MessageStatus status);
}
