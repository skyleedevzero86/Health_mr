package com.sleekydz86.emrclinical.reservation.service;

import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.lock.annotation.DistributedLock;
import com.sleekydz86.core.lock.service.IdempotencyService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.reservation.dto.ReservationCreateRequest;
import com.sleekydz86.emrclinical.reservation.entity.ReservationEntity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReservationRegistrationService {

    private static final Pattern REQUEST_KEY = Pattern.compile("[A-Za-z0-9._:-]{8,100}");
    private static final long PROCESSING_TTL_SECONDS = 60L;
    private static final long NUMBER_TTL_SECONDS = 3600L;
    private static final String NUMBER_MARK = "=";

    private final ReservationService reservationService;
    private final IdempotencyService idempotencyService;

    @DistributedLock(
            key = "'reservation:' + #request.patientNo + ':' + #request.reservationDate.toString()",
            waitTime = 5L,
            leaseTime = 10L
    )
    public ReservationEntity register(Long userId, String requestKey, ReservationCreateRequest request) {
        if (requestKey == null) {
            return reservationService.createReservation(request, userId);
        }
        if (!REQUEST_KEY.matcher(requestKey).matches()) {
            throw new ValidationException("X-Idempotency-Key 헤더는 영문 숫자와 . _ : - 로 8자에서 100자여야 합니다.");
        }
        if (userId == null) {
            throw new ValidationException("요청 사용자를 확인할 수 없습니다.");
        }
        String key = "reservation_register:" + TenantContext.requireTenantId() + ":" + userId + ":" + requestKey;
        String content = request.getPatientNo() + ":" + request.getReservationDate() + ":" + request.getUserId();

        boolean first;
        String stored = null;
        try {
            first = idempotencyService.claim(key, content, PROCESSING_TTL_SECONDS);
            if (!first) {
                stored = idempotencyService.read(key);
            }
        } catch (RuntimeException exception) {
            log.warn("중복 방지 저장소에 접속할 수 없어 같은 시각 예약이 있는지만 확인합니다", exception);
            return reservationService.createReservation(request, userId);
        }

        if (stored != null) {
            String[] earlier = stored.split(NUMBER_MARK, 2);
            if (!earlier[0].equals(content)) {
                throw new DuplicateException("같은 요청 키로 다른 내용의 예약 등록을 요청했습니다.");
            }
            if (earlier.length == 1) {
                throw new DuplicateException("같은 예약 요청을 처리하고 있습니다. 잠시 뒤 예약 목록을 확인해 주세요.");
            }
            return unchanged(Long.valueOf(earlier[1]), request);
        }

        ReservationEntity saved;
        try {
            saved = reservationService.createReservation(request, userId);
        } catch (RuntimeException exception) {
            if (first) {
                release(key);
            }
            throw exception;
        }
        remember(key, content + NUMBER_MARK + saved.getReservationId());
        return saved;
    }

    private ReservationEntity unchanged(Long reservationId, ReservationCreateRequest request) {
        ReservationEntity earlier = reservationService.getReservationById(reservationId);
        if (earlier.isCancelled() || !earlier.getReservationDate().equals(request.getReservationDate())) {
            throw new DuplicateException("이 요청으로 등록한 예약이 그 뒤에 취소되거나 변경됐습니다. 예약 목록을 확인해 주세요.");
        }
        return earlier;
    }

    private void remember(String key, String value) {
        try {
            idempotencyService.store(key, value, NUMBER_TTL_SECONDS);
        } catch (RuntimeException exception) {
            log.warn("예약은 등록했지만 중복 방지 저장소에 예약 번호를 남기지 못했습니다", exception);
        }
    }

    private void release(String key) {
        try {
            idempotencyService.delete(key);
        } catch (RuntimeException exception) {
            log.warn("중복 방지 키를 지우지 못했습니다", exception);
        }
    }
}
