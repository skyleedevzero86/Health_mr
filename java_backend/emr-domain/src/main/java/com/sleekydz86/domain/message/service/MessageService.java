package com.sleekydz86.domain.message.service;

import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.domain.common.service.BaseService;
import com.sleekydz86.domain.message.domain.service.MessageDomainService;
import com.sleekydz86.domain.message.dto.MessageListResponse;
import com.sleekydz86.domain.message.dto.MessageResponse;
import com.sleekydz86.domain.message.dto.MessageSendRequest;
import com.sleekydz86.domain.message.entity.MessageEntity;
import com.sleekydz86.domain.message.entity.MessageReadEntity;
import com.sleekydz86.domain.message.factory.MessageFactory;
import com.sleekydz86.domain.message.repository.MessageReadRepository;
import com.sleekydz86.domain.message.repository.MessageRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MessageService implements BaseService<MessageEntity, Long> {

    private final MessageRepository messageRepository;
    private final MessageReadRepository messageReadRepository;
    private final UserRepository userRepository;
    private final UserMembershipQuery membershipQuery;
    private final MessageFactory messageFactory;
    private final MessageDomainService messageDomainService;
    private final EventPublisher eventPublisher;

    @Transactional
    public MessageResponse sendMessage(Long senderId, MessageSendRequest request) {
        UserEntity sender = userRepository.findById(senderId)
                .orElseThrow(() -> new NotFoundException("발신자를 찾을 수 없습니다."));

        UserEntity receiver = findReceiver(request.getReceiverId());

        messageDomainService.validateMessageSend(sender, receiver);

        MessageEntity message = messageFactory.create(
                sender,
                receiver,
                request.getSubject(),
                request.getContent()
        );

        MessageEntity saved = messageRepository.save(message);

        eventPublisher.publish(new com.sleekydz86.core.event.domain.MessageSentEvent(
                saved.getMessageId(),
                saved.getSender().getId(),
                saved.getSender().getName(),
                saved.getReceiver().getId(),
                saved.getReceiver().getName(),
                saved.getMessageContent().getSubject(),
                saved.getSentAt()
        ));

        return MessageResponse.from(saved);
    }

    @Transactional
    public MessageResponse getMessage(Long messageId, Long userId) {
        MessageEntity message = messageRepository.findByMessageId(messageId)
                .orElseThrow(() -> new NotFoundException("메시지를 찾을 수 없습니다."));

        if (!messageDomainService.canReadMessage(message, userId) || !isVisibleHere(message)) {
            throw new NotFoundException("메시지를 찾을 수 없습니다.");
        }

        if (message.isDeleted()) {
            throw new NotFoundException("삭제된 메시지입니다.");
        }

        boolean firstRead = false;
        if (message.isReceivedBy(userId) && !message.isRead()) {
            firstRead = messageRepository.markRead(messageId, LocalDateTime.now()) == 1;
            message = messageRepository.findByMessageId(messageId)
                    .orElseThrow(() -> new NotFoundException("메시지를 찾을 수 없습니다."));
        }

        if (firstRead) {
            MessageReadEntity messageRead = MessageReadEntity.builder()
                    .message(message)
                    .user(userRepository.findById(userId).orElseThrow())
                    .readAt(message.getReadAt())
                    .build();
            messageReadRepository.save(messageRead);

            eventPublisher.publish(new com.sleekydz86.core.event.domain.MessageReadEvent(
                    message.getMessageId(),
                    userId,
                    userRepository.findById(userId).orElseThrow().getName(),
                    message.getReadAt()
            ));
        }

        return MessageResponse.from(message);
    }

    public MessageListResponse getSentMessages(Long userId) {
        List<MessageEntity> messages = messageRepository
                .findBySender_IdAndSenderDeletedFalse(userId);
        List<MessageResponse> responses = messages.stream()
                .filter(MessageService::isVisibleHere)
                .map(MessageResponse::from)
                .collect(Collectors.toList());
        return MessageListResponse.of(responses);
    }

    public MessageListResponse getReceivedMessages(Long userId) {
        List<MessageEntity> messages = messageRepository
                .findByReceiver_IdAndReceiverDeletedFalse(userId);
        List<MessageResponse> responses = messages.stream()
                .filter(MessageService::isVisibleHere)
                .map(MessageResponse::from)
                .collect(Collectors.toList());
        return MessageListResponse.of(responses);
    }

    public MessageListResponse getAllMessages(Long userId) {
        List<MessageEntity> messages = messageRepository
                .findBySender_IdOrReceiver_Id(userId, userId);
        List<MessageResponse> responses = messages.stream()
                .filter(MessageService::isVisibleHere)
                .filter(msg -> !msg.isDeleted())
                .filter(msg -> {
                    if (msg.isSentBy(userId)) {
                        return !msg.getSenderDeleted();
                    } else {
                        return !msg.getReceiverDeleted();
                    }
                })
                .map(MessageResponse::from)
                .collect(Collectors.toList());
        return MessageListResponse.of(responses);
    }

    @Transactional
    public void deleteMessage(Long messageId, Long userId) {
        MessageEntity message = messageRepository.findByMessageId(messageId)
                .orElseThrow(() -> new NotFoundException("메시지를 찾을 수 없습니다."));

        if (!messageDomainService.canDeleteMessage(message, userId) || !isVisibleHere(message)) {
            throw new NotFoundException("메시지를 찾을 수 없습니다.");
        }

        if (message.isSentBy(userId)) {
            message.deleteBySender();
        } else {
            message.deleteByReceiver();
        }

        messageRepository.save(message);
    }

    private UserEntity findReceiver(Long receiverId) {
        String institution = TenantContext.requireTenantId();
        return userRepository.findById(receiverId)
                .filter(user -> user.isAdmin()
                        || membershipQuery.findByUserIdAndInstitutionCode(receiverId, institution).isPresent())
                .orElseThrow(() -> new NotFoundException("수신자를 찾을 수 없습니다."));
    }

    private static boolean isVisibleHere(MessageEntity message) {
        String institution = message.getInttCd();
        return institution == null || institution.equals(TenantContext.getTenantId());
    }
}
