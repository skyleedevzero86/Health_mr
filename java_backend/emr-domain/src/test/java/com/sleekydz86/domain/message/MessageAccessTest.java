package com.sleekydz86.domain.message;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.domain.message.domain.service.MessageDomainService;
import com.sleekydz86.domain.message.entity.MessageEntity;
import com.sleekydz86.domain.message.factory.MessageFactory;
import com.sleekydz86.domain.message.repository.MessageReadRepository;
import com.sleekydz86.domain.message.repository.MessageRepository;
import com.sleekydz86.domain.message.service.MessageService;
import com.sleekydz86.domain.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MessageAccessTest {

    private final MessageRepository messages = mock(MessageRepository.class);
    private final MessageReadRepository reads = mock(MessageReadRepository.class);
    private final EventPublisher events = mock(EventPublisher.class);
    private final MessageEntity message = mock(MessageEntity.class);
    private final MessageService service = new MessageService(messages, reads, mock(UserRepository.class),
            mock(com.sleekydz86.domain.user.service.UserMembershipQuery.class),
            mock(MessageFactory.class), new MessageDomainService(), events);

    @BeforeEach
    void setUp() {
        when(messages.findByMessageId(1L)).thenReturn(Optional.of(message));
        when(messages.findByMessageId(2L)).thenReturn(Optional.empty());
        when(message.isSentBy(9L)).thenReturn(false);
        when(message.isReceivedBy(9L)).thenReturn(false);
    }

    @Test
    @DisplayName("남의 쪽지를 열면 없는 쪽지와 같은 응답이고 읽음 표시와 이벤트가 없다")
    void foreignMessageLooksLikeMissingMessage() {
        // given
        // when
        Throwable foreign = catchThrowable(() -> service.getMessage(1L, 9L));
        Throwable missing = catchThrowable(() -> service.getMessage(2L, 9L));

        // then
        assertThat(foreign).isInstanceOf(NotFoundException.class).hasMessage(missing.getMessage());
        verify(messages, never()).markRead(any(), any());
        verifyNoInteractions(reads, events);
    }

    @Test
    @DisplayName("남의 쪽지를 지우려 하면 없는 쪽지와 같은 응답이고 삭제 표시가 없다")
    void foreignMessageCannotBeDeleted() {
        // given
        // when
        Throwable foreign = catchThrowable(() -> service.deleteMessage(1L, 9L));
        Throwable missing = catchThrowable(() -> service.deleteMessage(2L, 9L));

        // then
        assertThat(foreign).isInstanceOf(NotFoundException.class).hasMessage(missing.getMessage());
        verify(message, never()).deleteBySender();
        verify(message, never()).deleteByReceiver();
        verify(messages, never()).save(any());
    }
}
