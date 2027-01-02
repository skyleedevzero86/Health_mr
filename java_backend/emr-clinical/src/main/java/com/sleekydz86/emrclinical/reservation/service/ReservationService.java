package com.sleekydz86.emrclinical.reservation.service;

import com.sleekydz86.core.common.time.DayEnd;
import com.sleekydz86.emrclinical.checkin.service.DoctorLeaves;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.page.RowChunks;
import com.sleekydz86.domain.common.page.StablePage;
import com.sleekydz86.emrclinical.reservation.dto.ReservationExportRow;
import com.sleekydz86.domain.notification.service.NotificationDraft;
import com.sleekydz86.domain.notification.service.NotificationPublisher;
import com.sleekydz86.domain.notification.type.NotificationType;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.domain.common.tenant.TenantGuard;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.event.domain.ReservationCreatedEvent;
import com.sleekydz86.core.event.domain.ReservationUpdatedEvent;
import com.sleekydz86.core.event.domain.ReservationCancelledEvent;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.lock.annotation.DistributedLock;
import com.sleekydz86.domain.common.service.BaseService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.service.CheckInService;
import com.sleekydz86.emrclinical.reservation.dto.ReservationCreateRequest;
import com.sleekydz86.emrclinical.reservation.dto.ReservationUpdateRequest;
import com.sleekydz86.emrclinical.reservation.entity.ReservationEntity;
import com.sleekydz86.emrclinical.reservation.notification.ReservationNotificationService;
import com.sleekydz86.emrclinical.reservation.repository.ReservationRepository;
import com.sleekydz86.emrclinical.types.ReservationStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import com.sleekydz86.core.audit.service.AuditService;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReservationService implements BaseService<ReservationEntity, Long> {

    private final ReservationRepository reservationRepository;
    private final PatientService patientService;
    private final UserService userService;
    private final EventPublisher eventPublisher;
    private final CheckInService checkInService;
    private final ReservationNotificationService reservationNotificationService;
    private final AuditService auditService;
    private final NotificationPublisher notificationPublisher;
    private final DoctorLeaves doctorLeaves;

    @Value("${clinical.integration.auto-create-checkin-on-reservation-complete:true}")
    private boolean autoCreateCheckInOnReservationComplete;

    public Optional<ReservationEntity> findNextVisit(Long patientNo) {
        return reservationRepository.findUpcoming(patientNo, TenantContext.requireTenantId(),
                List.of(ReservationStatus.PENDING, ReservationStatus.CONFIRMED), LocalDateTime.now(), Limit.of(1)).stream().findFirst();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationEntity createReservation(ReservationCreateRequest request, Long userId) {

        PatientEntity patient = patientService.getPatientInInstitution(request.getPatientNo());

        UserEntity user = null;
        if (userId != null && !TenantContext.isAdmin()) {
            user = userService.getMemberOfCurrentInstitution(userId);
        }
        if (request.getUserId() != null) {
            user = userService.getMemberOfCurrentInstitution(request.getUserId());
        }
        if (user == null && TenantContext.isAdmin()) {
            throw new BusinessException("담당의를 선택해 주세요.");
        }

        if (request.getReservationDate().isBefore(LocalDateTime.now())) {
            throw new BusinessException("예약 날짜는 미래 날짜만 가능합니다.");
        }

        boolean doctorAway = lockAndCheckAway(user, request.getReservationDate());
        if (isDoctor(user) || request.getUserId() != null) {
            userService.requireActiveMember(user.getId());
        }
        requireFreeTime(request.getPatientNo(), request.getReservationDate(), 0L);
        requireDoctorPresent(doctorAway);

        ReservationEntity reservation = ReservationEntity.builder()
                .patientEntity(patient)
                .userEntity(user)
                .reservationDate(request.getReservationDate())
                .reservationStatus(ReservationStatus.PENDING)
                .reservationYn("Y")
                .build();

        ReservationEntity saved = reservationRepository.save(reservation);

        eventPublisher.publish(new ReservationCreatedEvent(
                saved.getReservationId(),
                saved.getPatientEntity().getPatientNoValue(),
                saved.getPatientEntity().getPatientName(),
                saved.getReservationDate()));

        reservationNotificationService.sendReservationRegisteredNotification(saved);

        return saved;
    }

    @Transactional
    public ReservationEntity readReservationById(Long userId, Long reservationId, String reason) {
        ReservationEntity reservation = getReservationById(reservationId);
        auditService.logRead(userId, "Reservation", String.valueOf(reservationId), reason);
        return reservation;
    }

    @Transactional
    public Page<ReservationEntity> readReservationsByPatientNo(Long userId, Long patientNo, Pageable pageable, String reason) {
        Page<ReservationEntity> reservations = getReservationsByPatientNo(patientNo, pageable);
        auditService.logRead(userId, "Reservation", "patient:" + patientNo, reason);
        return reservations;
    }

    @Transactional
    public List<ReservationEntity> readReservationsByDate(Long userId, LocalDate date, String reason) {
        List<ReservationEntity> reservations = getReservationsByDate(date);
        auditService.logRead(userId, "Reservation", "date:" + date, reason);
        return reservations;
    }

    @Transactional
    public List<ReservationEntity> readReservationsByDateRange(Long userId, LocalDate start, LocalDate end, String reason) {
        List<ReservationEntity> reservations = getReservationsByDateRange(start, end);
        auditService.logRead(userId, "Reservation", "date-range:" + start + "~" + end, reason);
        return reservations;
    }

    @Transactional
    public List<ReservationEntity> readTodayReservations(Long userId, String reason) {
        List<ReservationEntity> reservations = getTodayReservations();
        auditService.logRead(userId, "Reservation", "today", reason);
        return reservations;
    }

    @Transactional
    public Page<ReservationEntity> readReservationsByStatus(Long userId, ReservationStatus status, Pageable pageable, String reason) {
        Page<ReservationEntity> reservations = getReservationsByStatus(status, pageable);
        auditService.logRead(userId, "Reservation", "status:" + status, reason);
        return reservations;
    }

    @Transactional
    public List<ReservationEntity> readReservationsByDoctor(Long userId, Long doctorId, LocalDate date, String reason) {
        List<ReservationEntity> reservations = getReservationsByDoctor(doctorId, date);
        String target = date == null ? "doctor:" + doctorId : "doctor:" + doctorId + ":date:" + date;
        auditService.logRead(userId, "Reservation", target, reason);
        return reservations;
    }

    @Transactional
    public Page<ReservationEntity> readAllReservations(Long userId, Pageable pageable, String reason) {
        Page<ReservationEntity> reservations = getAllReservations(pageable);
        auditService.logRead(userId, "Reservation", "all", reason);
        return reservations;
    }

    @Transactional
    public void exportReservations(Long userId, Long patientNo, LocalDate startDate, LocalDate endDate, String reason,
                                   Consumer<ReservationExportRow> sink) {
        String institution = TenantContext.requireTenantId();
        String target;
        if (patientNo == null && startDate != null && endDate != null) {
            LocalDateTime end = DayEnd.of(endDate);
            RowChunks.forEach(last -> reservationRepository.findExportRowsByPeriod(institution,
                    last == null ? startDate.atStartOfDay() : last.reservationDate(), end,
                    last == null ? 0L : last.reservationId(), Limit.of(RowChunks.SIZE)), sink);
            target = "export:date-range:" + startDate + "~" + endDate;
        } else {
            if (patientNo != null) {
                patientService.getPatientInInstitution(patientNo);
            }
            RowChunks.forEach(last -> reservationRepository.findExportRows(institution, patientNo,
                    last == null ? 0L : last.reservationId(), Limit.of(RowChunks.SIZE)), sink);
            target = patientNo != null ? "export:patient:" + patientNo : "export:all";
        }
        auditService.logRead(userId, "Reservation", target, reason);
    }

    public ReservationEntity getReservationById(Long reservationId) {
        return TenantGuard.requireOwned(
                validateExists(reservationRepository, reservationId, "예약을 찾을 수 없습니다. ID: " + reservationId),
                "예약을 찾을 수 없습니다. ID: " + reservationId);
    }

    public Page<ReservationEntity> getReservationsByPatientNo(Long patientNo, Pageable pageable) {

        patientService.getPatientInInstitution(patientNo);
        return withPeople(reservationRepository.findByPatientNoAndInttCd(patientNo, TenantContext.requireTenantId(), stable(pageable)));
    }

    public List<ReservationEntity> getReservationsByDate(LocalDate date) {
        return withPeople(reservationRepository.findByPeriodAndInttCd(
                date.atStartOfDay(), DayEnd.of(date), TenantContext.requireTenantId()));
    }

    public List<ReservationEntity> getReservationsByDateRange(LocalDate start, LocalDate end) {
        LocalDateTime startDateTime = start.atStartOfDay();
        LocalDateTime endDateTime = DayEnd.of(end);
        return withPeople(reservationRepository.findByPeriodAndInttCd(startDateTime, endDateTime, TenantContext.requireTenantId()));
    }

    public List<ReservationEntity> getTodayReservations() {
        return getReservationsByDate(LocalDate.now());
    }

    public Page<ReservationEntity> getReservationsByStatus(ReservationStatus status, Pageable pageable) {
        return withPeople(reservationRepository.findByStatusAndInttCd(status, TenantContext.requireTenantId(), stable(pageable)));
    }

    public List<ReservationEntity> getReservationsByDoctor(Long doctorId, LocalDate date) {

        userService.getUserInInstitution(doctorId);

        List<ReservationEntity> allReservations = reservationRepository.findByDoctorIdAndInttCd(doctorId, TenantContext.requireTenantId());

        if (date != null) {
            return withPeople(allReservations.stream()
                    .filter(r -> r.getReservationDate().toLocalDate().equals(date))
                    .toList());
        }

        return withPeople(allReservations);
    }

    private void notifyReservation(ReservationEntity reservation, NotificationType type, String title, String body, String dedupeKey) {
        java.util.List<Long> extra = reservation.getUserEntity() != null
                ? java.util.List.of(reservation.getUserEntity().getId()) : java.util.List.of();
        notificationPublisher.publish(new NotificationDraft(
                TenantContext.requireTenantId(), java.util.Set.of(RoleType.STAFF), extra, type, title, body,
                "RESERVATION", String.valueOf(reservation.getReservationId()), dedupeKey));
    }

    private Page<ReservationEntity> withPeople(Page<ReservationEntity> page) {
        withPeople(page.getContent());
        return page;
    }

    private List<ReservationEntity> withPeople(List<ReservationEntity> reservations) {
        RowChunks.split(reservations.stream().map(ReservationEntity::getReservationId).toList(), reservationRepository::loadPeople);
        return reservations;
    }

    private static Pageable stable(Pageable pageable) {
        return StablePage.of(pageable, ReservationEntity.class, "reservationId");
    }

    public Page<ReservationEntity> getAllReservations(Pageable pageable) {
        return withPeople(reservationRepository.findAllByInttCd(TenantContext.requireTenantId(), stable(pageable)));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    @DistributedLock(
            key = "'reservation_update:' + #reservationId",
            waitTime = 3L,
            leaseTime = 10L
    )
    public ReservationEntity updateReservation(Long reservationId, ReservationUpdateRequest request) {
        ReservationEntity reservation = getReservationForUpdate(reservationId);

        if (reservation.getReservationStatus() == ReservationStatus.CANCELLED) {
            throw new BusinessException("취소된 예약은 수정할 수 없습니다.");
        }

        if (reservation.getReservationStatus() == ReservationStatus.COMPLETED) {
            throw new BusinessException("완료된 예약은 수정할 수 없습니다.");
        }

        if (request.getNewReservationDate() != null && request.getNewReservationDate().isBefore(LocalDateTime.now())) {
            throw new BusinessException("예약 날짜는 미래 날짜만 가능합니다.");
        }

        boolean cancelling = "N".equals(request.getReservationYn());
        boolean moving = !cancelling && request.getNewReservationDate() != null
                && !request.getNewReservationDate().equals(reservation.getReservationDate());
        boolean doctorAway = moving && lockAndCheckAway(reservation.getUserEntity(), request.getNewReservationDate());
        if (moving && isDoctor(reservation.getUserEntity()) && !userService.lockActiveMember(reservation.getUserEntity().getId())) {
            throw new BusinessException("담당의가 정지되었거나 승인되지 않았거나 이 병원 소속이 아니어서 시각을 바꿀 수 없습니다. 예약을 취소하고 다른 의사로 다시 예약해 주세요.");
        }
        if (moving) {
            requireFreeTime(reservation.getPatientEntity().getPatientNoValue(), request.getNewReservationDate(), reservationId);
        }

        if (movesToOtherDay(reservation, request)) {
            checkInService.requireReservationMovable(reservationId);
        }

        if (cancelling) {
            checkInService.requireReservationCancellable(reservationId);
            reservation.cancel(
                    request.getReservationChangeCause() != null ? request.getReservationChangeCause() : "예약 취소");
        } else {
            requireDoctorPresent(doctorAway);
            reservation.update(request.getNewReservationDate(), request.getReservationChangeCause());
        }

        ReservationEntity saved = reservationRepository.save(reservation);

        if (cancelling && request.getNewReservationDate() != null) {
            announceCancelled(saved, request.getReservationChangeCause());
        } else if (moving) {
            eventPublisher.publish(new ReservationUpdatedEvent(
                    saved.getReservationId(),
                    saved.getPatientEntity().getPatientNoValue(),
                    saved.getReservationDate()));

            reservationNotificationService.sendReservationUpdatedNotification(saved);
            notifyReservation(saved, NotificationType.RESERVATION_CHANGED, "예약 변경",
                    "예약 번호 " + saved.getReservationId() + " 의 일정이 변경되었습니다.",
                    "RES_UPDATE:" + saved.getReservationId() + ":" + saved.getReservationDate());
        }

        return saved;
    }

    @Transactional
    @DistributedLock(
            key = "'reservation_cancel:' + #reservationId",
            waitTime = 3L,
            leaseTime = 10L
    )
    public void cancelReservation(Long reservationId, String cancelReason) {
        ReservationEntity reservation = getReservationForUpdate(reservationId);

        if (reservation.getReservationStatus() == ReservationStatus.CANCELLED) {
            throw new BusinessException("이미 취소된 예약입니다.");
        }

        if (reservation.getReservationStatus() == ReservationStatus.COMPLETED) {
            throw new BusinessException("완료된 예약은 취소할 수 없습니다.");
        }

        checkInService.requireReservationCancellable(reservationId);
        reservation.cancel(cancelReason != null ? cancelReason : "예약 취소");
        reservationRepository.save(reservation);
        announceCancelled(reservation, cancelReason);
    }

    private void announceCancelled(ReservationEntity reservation, String cancelReason) {
        eventPublisher.publish(new ReservationCancelledEvent(
                reservation.getReservationId(),
                reservation.getPatientEntity().getPatientNoValue(),
                cancelReason));

        reservationNotificationService.sendReservationCancelledNotification(reservation, cancelReason);
        notifyReservation(reservation, NotificationType.RESERVATION_CANCELLED, "예약 취소",
                "예약 번호 " + reservation.getReservationId() + " 이 취소되었습니다.",
                "RES_CANCEL:" + reservation.getReservationId());
    }

    @Transactional
    public void confirmReservation(Long reservationId) {
        ReservationEntity reservation = getReservationForUpdate(reservationId);

        if (reservation.getReservationStatus() == ReservationStatus.CONFIRMED) {
            throw new BusinessException("이미 확인된 예약입니다.");
        }

        if (reservation.getReservationStatus() == ReservationStatus.CANCELLED) {
            throw new BusinessException("취소된 예약은 확인할 수 없습니다.");
        }

        if (reservation.getReservationStatus() == ReservationStatus.COMPLETED) {
            throw new BusinessException("완료된 예약은 확인할 수 없습니다.");
        }

        reservation.confirm();
        reservationRepository.save(reservation);
    }

    @Transactional
    public void completeReservation(Long reservationId) {
        ReservationEntity reservation = getReservationForUpdate(reservationId);

        if (reservation.getReservationStatus() == ReservationStatus.COMPLETED) {
            throw new BusinessException("이미 완료된 예약입니다.");
        }

        if (!reservation.isConfirmed()) {
            throw new BusinessException("확인된 예약만 완료할 수 있습니다.");
        }

        reservation.complete();
        reservationRepository.save(reservation);

        if (autoCreateCheckInOnReservationComplete && !checkInService.hasActiveCheckInFor(reservationId)) {
            checkInService.createCheckInFromReservation(reservation);
        }
    }

    @Transactional
    public void completeReservationByCheckInId(Long checkInId) {
        CheckInEntity checkIn = checkInService.getCheckInById(checkInId);
        if (checkIn.getReservationId() == null) {
            return;
        }
        reservationRepository.findByIdAndInttCdForUpdate(checkIn.getReservationId(), TenantContext.requireTenantId())
                .filter(ReservationEntity::isConfirmed)
                .filter(reservation -> isReservationOfVisit(reservation, checkIn))
                .ifPresent(reservation -> {
                    reservation.complete();
                    reservationRepository.save(reservation);
                });
    }

    private boolean lockAndCheckAway(UserEntity doctor, LocalDateTime at) {
        return isDoctor(doctor) && doctorLeaves.lockAndCheck(doctor.getId(), List.of(at));
    }

    private static boolean isDoctor(UserEntity user) {
        return user != null && user.getRole() == RoleType.DOCTOR;
    }

    private void requireFreeTime(Long patientNo, LocalDateTime at, Long exceptId) {
        patientService.lockPatientInInstitution(patientNo);
        if (reservationRepository.existsActiveAt(patientNo, at, TenantContext.requireTenantId(), exceptId)) {
            throw new DuplicateException("이미 예약된 시간입니다.");
        }
    }

    private void requireDoctorPresent(boolean away) {
        if (away) {
            throw new BusinessException("담당의가 휴진인 시간입니다. 다른 시간이나 다른 의사를 골라 주세요.");
        }
    }

    private static boolean movesToOtherDay(ReservationEntity reservation, ReservationUpdateRequest request) {
        return !"N".equals(request.getReservationYn()) && request.getNewReservationDate() != null
                && !request.getNewReservationDate().toLocalDate().equals(reservation.getReservationDate().toLocalDate());
    }

    private static boolean isReservationOfVisit(ReservationEntity reservation, CheckInEntity checkIn) {
        return reservation.getPatientEntity().getPatientNoValue().equals(checkIn.getPatientEntity().getPatientNoValue())
                && reservation.getReservationDate().toLocalDate().equals(checkIn.getCheckInDate().toLocalDate());
    }

    private ReservationEntity getReservationForUpdate(Long reservationId) {
        return reservationRepository.findByIdAndInttCdForUpdate(reservationId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("예약을 찾을 수 없습니다. ID: " + reservationId));
    }
}
