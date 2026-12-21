package com.sleekydz86.domain.notification;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.notification.repository.NotificationRepository;
import com.sleekydz86.domain.notification.service.NotificationDraft;
import com.sleekydz86.domain.notification.service.NotificationPublisher;
import com.sleekydz86.domain.notification.service.NotificationService;
import com.sleekydz86.domain.notification.type.NotificationType;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.RoleType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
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
        when(u.getId()).thenReturn(id);
        when(u.getRole()).thenReturn(role);
        return u;
    }

    private NotificationDraft draft(Set<RoleType> roles, List<Long> extra) {
        return new NotificationDraft("T001", roles, extra, NotificationType.TREATMENT_CALLED, "제목", "내용", "TREATMENT", "9", "CALL:9");
    }

    @Test
    void 지정한_역할의_현재_기관_직원에게만_알림을_만든다() {
        when(userRepository.findActiveByInstitution("T001")).thenReturn(List.of(user(1, RoleType.NURSE), user(2, RoleType.DOCTOR), user(3, RoleType.STAFF)));
        when(repository.insertIgnore(anyString(), anyLong(), anyString(), any(), any(), any(), any(), anyString(), any())).thenReturn(1);

        int created = service.createForRecipients(draft(Set.of(RoleType.NURSE, RoleType.STAFF), null));

        assertEquals(2, created);
        verify(repository).insertIgnore(eq("T001"), eq(1L), any(), any(), any(), any(), any(), eq("CALL:9"), any(LocalDateTime.class));
        verify(repository, never()).insertIgnore(any(), eq(2L), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void 같은_기관이_아닌_추가_수신자는_무시한다() {
        when(userRepository.findActiveByInstitution("T001")).thenReturn(List.of(user(1, RoleType.NURSE)));

        service.createForRecipients(draft(Set.of(), List.of(77L)));

        verify(repository, never()).insertIgnore(any(), anyLong(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void 중복_방지_키로_이미_있으면_새로_만들지_않고_0건이다() {
        when(userRepository.findActiveByInstitution("T001")).thenReturn(List.of(user(1, RoleType.NURSE)));
        when(repository.insertIgnore(any(), anyLong(), any(), any(), any(), any(), any(), any(), any())).thenReturn(0);

        assertEquals(0, service.createForRecipients(draft(Set.of(RoleType.NURSE), null)));
    }

    @Test
    void 목록은_본인과_현재_기관_조건으로만_조회하고_알_수_없는_종류는_거절한다() {
        service.list(5L, "TREATMENT_CALLED", true, 0, 9999);

        verify(repository).search(eq(5L), eq("T001"), eq("TREATMENT_CALLED"), eq(true),
                org.mockito.ArgumentMatchers.argThat(p -> p.getPageSize() == 100));
        assertThrows(ValidationException.class, () -> service.list(5L, "NOPE", false, 0, 20));
    }

    @Test
    void 남의_알림이나_다른_기관_알림을_읽음_처리하면_404다() {
        when(repository.markRead(eq(9L), eq(5L), eq("T001"), any())).thenReturn(0);
        when(repository.existsOwned(9L, 5L, "T001")).thenReturn(false);

        assertThrows(NotFoundException.class, () -> service.markRead(5L, 9L));
    }

    @Test
    void 이미_읽은_알림을_다시_읽음_처리해도_오류가_없다() {
        when(repository.markRead(eq(9L), eq(5L), eq("T001"), any())).thenReturn(0);
        when(repository.existsOwned(9L, 5L, "T001")).thenReturn(true);

        assertDoesNotThrow(() -> service.markRead(5L, 9L));
    }

    @Test
    void 현재_기관이_없으면_관리자도_403이다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> service.unreadCount(1L));
        assertThrows(ForbiddenException.class, () -> service.list(1L, null, false, 0, 20));
        verify(repository, never()).countUnread(anyLong(), anyString());
    }

    @Test
    void 알림_생성이_실패해도_발행자는_예외를_밖으로_던지지_않는다() {
        NotificationService failing = mock(NotificationService.class);
        doThrow(new IllegalStateException("저장소 장애")).when(failing).createForRecipients(any());
        NotificationPublisher publisher = new NotificationPublisher(failing);

        assertDoesNotThrow(() -> publisher.publish(draft(Set.of(RoleType.NURSE), null)));
        verify(failing, times(1)).createForRecipients(any());
    }
}
