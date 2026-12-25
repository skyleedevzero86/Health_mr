package com.sleekydz86.emrclinical;

import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.lock.service.IdempotencyService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.reservation.dto.ReservationCreateRequest;
import com.sleekydz86.emrclinical.reservation.entity.ReservationEntity;
import com.sleekydz86.emrclinical.reservation.service.ReservationRegistrationService;
import com.sleekydz86.emrclinical.reservation.service.ReservationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReservationRegistrationServiceTest {

    private static final LocalDateTime VISIT = LocalDateTime.of(2030, 1, 7, 9, 30);
    private static final String REQUEST_KEY = "form-0001";
    private static final String STORED_KEY = "reservation_register:T001:5:" + REQUEST_KEY;
    private static final String CONTENT = "31:2030-01-07T09:30:7";

    private final ReservationService reservationService = mock(ReservationService.class);
    private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
    private final ReservationRegistrationService service =
            new ReservationRegistrationService(reservationService, idempotencyService);
    private final ReservationEntity saved = mock(ReservationEntity.class);
    private final ReservationCreateRequest request = new ReservationCreateRequest();

    @BeforeEach
    void setUp() {
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
        request.setPatientNo(31L);
        request.setReservationDate(VISIT);
        request.setUserId(7L);
        when(saved.getReservationId()).thenReturn(90L);
        when(saved.getReservationDate()).thenReturn(VISIT);
        when(reservationService.createReservation(request, 5L)).thenReturn(saved);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("처음 온 요청은 등록하고 병원과 직원과 요청 키로 만든 이름에 예약 번호를 남긴다")
    void storesNumberUnderInstitutionAndMember() {
        // given
        when(idempotencyService.claim(STORED_KEY, CONTENT, 60L)).thenReturn(true);

        // when
        ReservationEntity result = service.register(5L, REQUEST_KEY, request);

        // then
        assertThat(result).isSameAs(saved);
        verify(idempotencyService).claim(STORED_KEY, CONTENT, 60L);
        verify(idempotencyService).store(STORED_KEY, CONTENT + "=90", 3600L);
        verify(idempotencyService, never()).delete(anyString());
    }

    @Test
    @DisplayName("저장소에 접속하지 못하면 등록만 하고 번호를 남기려 하지 않는다")
    void registersWhenStoreIsUnavailable() {
        // given
        when(idempotencyService.claim(anyString(), anyString(), anyLong())).thenThrow(new IllegalStateException("접속 실패"));

        // when
        ReservationEntity result = service.register(5L, REQUEST_KEY, request);

        // then
        assertThat(result).isSameAs(saved);
        verify(reservationService).createReservation(request, 5L);
        verify(idempotencyService, never()).store(anyString(), anyString(), anyLong());
    }

    @Test
    @DisplayName("예약 번호를 남기지 못해도 등록한 예약을 돌려주고 요청 키는 지우지 않는다")
    void keepsReservationWhenNumberIsNotStored() {
        // given
        when(idempotencyService.claim(anyString(), anyString(), anyLong())).thenReturn(true);
        doThrow(new IllegalStateException("접속 실패")).when(idempotencyService).store(anyString(), anyString(), anyLong());

        // when
        ReservationEntity result = service.register(5L, REQUEST_KEY, request);

        // then
        assertThat(result).isSameAs(saved);
        verify(idempotencyService, never()).delete(anyString());
    }

    @Test
    @DisplayName("처음 요청이 아직 끝나지 않았으면 같은 요청은 등록을 시작하지 않고 409 로 거절하며 처음 요청의 키도 지우지 않는다")
    void unfinishedRequestIsNotStartedTwice() {
        // given
        when(idempotencyService.claim(anyString(), anyString(), anyLong())).thenReturn(false);
        when(idempotencyService.read(STORED_KEY)).thenReturn(CONTENT);

        // when
        Throwable thrown = catchThrowable(() -> service.register(5L, REQUEST_KEY, request));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class).hasMessageContaining("처리하고 있습니다");
        verify(reservationService, never()).createReservation(any(), anyLong());
        verify(idempotencyService, never()).delete(anyString());
        verify(idempotencyService, never()).store(anyString(), anyString(), anyLong());
    }

    @Test
    @DisplayName("확인하는 사이 요청 키가 사라졌으면 보통 등록으로 처리하고 실패해도 남의 키는 지우지 않는다")
    void vanishedKeyIsRegisteredWithoutOwningIt() {
        // given
        when(idempotencyService.claim(anyString(), anyString(), anyLong())).thenReturn(false);
        when(reservationService.createReservation(request, 5L)).thenReturn(saved)
                .thenThrow(new DuplicateException("이미 예약된 시간입니다."));

        // when
        ReservationEntity result = service.register(5L, REQUEST_KEY, request);
        Throwable thrown = catchThrowable(() -> service.register(5L, REQUEST_KEY, request));

        // then
        assertThat(result).isSameAs(saved);
        assertThat(thrown).isInstanceOf(DuplicateException.class).hasMessage("이미 예약된 시간입니다.");
        verify(idempotencyService).store(STORED_KEY, CONTENT + "=90", 3600L);
        verify(idempotencyService, never()).delete(anyString());
    }

    @Test
    @DisplayName("처음 온 요청이 실패하면 요청 키를 지우고 오류는 그대로 알린다")
    void firstFailureReleasesKey() {
        // given
        when(idempotencyService.claim(anyString(), anyString(), anyLong())).thenReturn(true);
        when(reservationService.createReservation(request, 5L)).thenThrow(new DuplicateException("이미 예약된 시간입니다."));

        // when
        Throwable thrown = catchThrowable(() -> service.register(5L, REQUEST_KEY, request));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class).hasMessage("이미 예약된 시간입니다.");
        verify(idempotencyService).delete(STORED_KEY);
    }

    @Test
    @DisplayName("요청 키가 없으면 저장소를 쓰지 않고 지금처럼 등록한다")
    void withoutKeyOnlyRegisters() {
        // given
        when(idempotencyService.claim(anyString(), anyString(), anyLong())).thenReturn(false);

        // when
        ReservationEntity result = service.register(5L, null, request);

        // then
        assertThat(result).isSameAs(saved);
        verify(idempotencyService, never()).claim(anyString(), anyString(), anyLong());
        verify(idempotencyService, never()).store(anyString(), anyString(), anyLong());
    }
}
