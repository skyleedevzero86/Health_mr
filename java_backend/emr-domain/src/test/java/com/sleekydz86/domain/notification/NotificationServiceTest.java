package com.sleekydz86.domain.notification;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.notification.repository.NotificationRepository;
import com.sleekydz86.domain.notification.service.NotificationDraft;
import com.sleekydz86.domain.notification.service.NotificationPublisher;
import com.sleekydz86.domain.notification.service.NotificationService;
import com.sleekydz86.domain.notification.service.UnhandledNotice;
import com.sleekydz86.domain.notification.service.UnhandledNotificationService;
import com.sleekydz86.domain.notification.type.UnhandledReason;
import com.sleekydz86.domain.notification.type.NotificationType;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationServiceTest {

    private NotificationRepository repository;
    private UserRepository userRepository;
    private NotificationService service;

    @BeforeEach
    void setUp() {
        repository = mock(NotificationRepository.class);
        userRepository = mock(UserRepository.class);
        service = new NotificationService(repository, userRepository);
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private UserEntity user(long id, RoleType role) {
        UserEntity u = mock(UserEntity.class);
        org.mockito.Mockito.lenient().when(u.getId()).thenReturn(id);
        org.mockito.Mockito.lenient().when(u.getRole()).thenReturn(role);
        return u;
    }

    private NotificationDraft draft(Set<RoleType> roles, List<Long> extra) {
        return new NotificationDraft("T001", roles, extra, NotificationType.TREATMENT_CALLED, "제목", "내용", "TREATMENT", "9", "CALL:9");
    }

    @Test
    @DisplayName("지정한 역할의 현재 기관 직원에게만 알림을 만든다")
    void createsNotificationsOnlyForRolesInCurrentInstitution() {
        // given
        org.mockito.Mockito.doReturn(List.of(user(1, RoleType.NURSE), user(2, RoleType.DOCTOR), user(3, RoleType.STAFF))).when(userRepository).findActiveByInstitution("T001");
        when(repository.insertIgnore(anyString(), anyLong(), anyString(), any(), any(), any(), any(), anyString(), any())).thenReturn(1);

        // when
        int created = service.createForRecipients(draft(Set.of(RoleType.NURSE, RoleType.STAFF), null));

        // then
        assertEquals(2, created);
        verify(repository).insertIgnore(eq("T001"), eq(1L), any(), any(), any(), any(), any(), eq("CALL:9"), any(LocalDateTime.class));
        verify(repository, never()).insertIgnore(any(), eq(2L), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("같은 기관이 아닌 추가 수신자는 무시한다")
    void ignoresExtraRecipientsOutsideInstitution() {
        // given
        org.mockito.Mockito.doReturn(List.of(user(1, RoleType.NURSE))).when(userRepository).findActiveByInstitution("T001");

        // when
        service.createForRecipients(draft(Set.of(), List.of(77L)));

        // then
        verify(repository, never()).insertIgnore(any(), anyLong(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("중복 방지 키로 이미 있으면 새로 만들지 않고 0건이다")
    void createsNothingWhenDedupKeyAlreadyExists() {
        // given
        org.mockito.Mockito.doReturn(List.of(user(1, RoleType.NURSE))).when(userRepository).findActiveByInstitution("T001");
        when(repository.insertIgnore(any(), anyLong(), any(), any(), any(), any(), any(), any(), any())).thenReturn(0);

        // when
        int created = service.createForRecipients(draft(Set.of(RoleType.NURSE), null));

        // then
        assertEquals(0, created);
    }

    @Test
    @DisplayName("목록은 본인과 현재 기관 조건으로만 조회하고 알 수 없는 종류는 거절한다")
    void listQueriesOwnerAndInstitutionOnlyAndRejectsUnknownType() {
        // given
        long userId = 5L;
        when(repository.search(any(), any(), any(), anyBoolean(), any())).thenReturn(org.springframework.data.domain.Page.empty());

        // when
        service.list(userId, "TREATMENT_CALLED", true, 0, 9999);
        ValidationException thrown = assertThrows(ValidationException.class, () -> service.list(userId, "NOPE", false, 0, 20));

        // then
        verify(repository).search(eq(5L), eq("T001"), eq("TREATMENT_CALLED"), eq(true),
                org.mockito.ArgumentMatchers.argThat(p -> p.getPageSize() == 100));
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("남의 알림이나 다른 기관 알림을 읽음 처리하면 404다")
    void markReadOfOthersOrOtherInstitutionNotificationIsNotFound() {
        // given
        when(repository.markRead(eq(9L), eq(5L), eq("T001"), any())).thenReturn(0);
        when(repository.existsOwned(9L, 5L, "T001")).thenReturn(false);

        // when
        NotFoundException thrown = assertThrows(NotFoundException.class, () -> service.markRead(5L, 9L));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("이미 읽은 알림을 다시 읽음 처리해도 오류가 없다")
    void markReadOnAlreadyReadNotificationDoesNotFail() {
        // given
        when(repository.markRead(eq(9L), eq(5L), eq("T001"), any())).thenReturn(0);
        when(repository.existsOwned(9L, 5L, "T001")).thenReturn(true);

        // when
        // then
        assertDoesNotThrow(() -> service.markRead(5L, 9L));
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 403이다")
    void forbidsAdminWithoutCurrentInstitution() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException unreadThrown = assertThrows(ForbiddenException.class, () -> service.unreadCount(1L));
        ForbiddenException listThrown = assertThrows(ForbiddenException.class, () -> service.list(1L, null, false, 0, 20));

        // then
        assertNotNull(unreadThrown);
        assertNotNull(listThrown);
        verify(repository, never()).countUnread(anyLong(), anyString());
    }

    @Test
    @DisplayName("받을 직원이 없거나 보내기에 실패하면 예외 없이 미처리로 남긴다")
    void undeliveredNotificationIsRecorded() {
        // given
        NotificationService sender = mock(NotificationService.class);
        UnhandledNotificationService unhandled = mock(UnhandledNotificationService.class);
        NotificationPublisher publisher = new NotificationPublisher(sender, unhandled);
        UnhandledNotice notice = new UnhandledNotice("T001", "담당의 대기", "CHECKIN", "9", "CHECKIN_9_0");
        org.mockito.Mockito.when(sender.deliver(any())).thenReturn(true, false).thenThrow(new IllegalStateException("저장소 장애"));
        doThrow(new IllegalStateException("저장소 장애")).when(unhandled).record(notice, UnhandledReason.SEND_FAILED);
        doThrow(new IllegalStateException("저장소 장애")).when(unhandled).closeDelivered(notice);

        // when
        // then
        for (int attempt = 0; attempt < 3; attempt++) {
            assertDoesNotThrow(() -> publisher.publishOrRecord(notice, () -> null));
        }
        verify(unhandled, times(1)).closeDelivered(notice);
        verify(unhandled, times(1)).record(notice, UnhandledReason.NO_RECIPIENT);
        verify(unhandled, times(1)).record(notice, UnhandledReason.SEND_FAILED);
    }

    @Test
    @DisplayName("알림 생성이 실패해도 발행자는 예외를 밖으로 던지지 않는다")
    void publisherSwallowsNotificationCreationFailure() {
        // given
        NotificationService failing = mock(NotificationService.class);
        doThrow(new IllegalStateException("저장소 장애")).when(failing).createForRecipients(any());
        NotificationPublisher publisher = new NotificationPublisher(failing, mock(UnhandledNotificationService.class));

        // when
        // then
        assertDoesNotThrow(() -> publisher.publish(draft(Set.of(RoleType.NURSE), null)));
        verify(failing, times(1)).createForRecipients(any());
    }
}
