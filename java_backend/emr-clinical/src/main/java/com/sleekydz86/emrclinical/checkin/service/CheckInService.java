package com.sleekydz86.emrclinical.checkin.service;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.tenant.TenantGuard;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.domain.common.service.BaseService;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.service.DepartmentService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.AssignmentAction;
import com.sleekydz86.emrclinical.checkin.entity.CheckInAssignmentHistoryEntity;
import com.sleekydz86.emrclinical.checkin.repository.CheckInAssignmentHistoryRepository;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.repository.CheckInRepository;
import com.sleekydz86.emrclinical.reservation.entity.ReservationEntity;
import com.sleekydz86.emrclinical.reservation.repository.ReservationRepository;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.core.audit.service.AuditService;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;
import java.util.Set;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CheckInService implements BaseService<CheckInEntity, Long> {

    private final CheckInRepository checkInRepository;
    private final PatientService patientService;
    private final UserService userService;
    private final DepartmentService departmentService;
    private final AuditService auditService;
    private final AssignmentNotifier assignmentNotifier;
    private final CheckInAssignmentHistoryRepository historyRepository;
    private final DoctorAssigner doctorAssigner;
    private final ReservationRepository reservationRepository;
    private final DoctorLeaves doctorLeaves;

    @Transactional
    public CheckInEntity readCheckInById(Long userId, Long checkInId, String reason) {
        CheckInEntity checkIn = getCheckInById(checkInId);
        auditService.logRead(userId, "CheckIn", String.valueOf(checkInId), reason);
        return checkIn;
    }

    @Transactional
    public List<CheckInEntity> readCheckInsByPatientNo(Long userId, Long patientNo, String reason) {
        List<CheckInEntity> checkIns = getCheckInsByPatientNo(patientNo);
        auditService.logRead(userId, "CheckIn", "patient:" + patientNo, reason);
        return checkIns;
    }

    public CheckInEntity getById(Long id) {
        return TenantGuard.requireOwned(
                validateExists(checkInRepository, id, "접수를 찾을 수 없습니다. ID: " + id),
                "접수를 찾을 수 없습니다. ID: " + id);
    }

    public CheckInEntity getCheckInById(Long checkInId) {
        String inttCd = TenantContext.requireTenantId();
        return checkInRepository.findDetailByIdAndInttCd(checkInId, inttCd)
                .or(() -> checkInRepository.findByCheckInIdAndInttCd(checkInId, inttCd))
                .orElseThrow(() -> new NotFoundException("접수를 찾을 수 없습니다. ID: " + checkInId));
    }

    @Transactional
    public CheckInEntity createCheckInFromReservation(ReservationEntity reservation) {
        TenantGuard.requireOwned(reservation, "예약을 찾을 수 없습니다. ID: " + reservation.getReservationId());
        PatientEntity patient = patientService.getPatientInInstitution(reservation.getPatientEntity().getPatientNoValue());
        UserEntity user = reservation.getUserEntity() != null
                ? userService.getMemberOfCurrentInstitution(reservation.getUserEntity().getId()) : null;
        DepartmentEntity department = user != null ? user.getDepartment() : null;
        if (department == null) {
            throw new BusinessException("예약 담당자의 진료과가 없어 접수할 수 없습니다.");
        }
        if (checkInRepository.existsActiveByPatientDayAndDepartment(
                patient.getPatientNoValue(), LocalDate.now(), department.getId())) {
            throw new DuplicateException("이미 같은 날 같은 진료과로 접수된 환자입니다.");
        }

        boolean onDuty = user.getRole() == RoleType.DOCTOR
                && doctorAssigner.isOnDuty(TenantContext.requireTenantId(), user.getId())
                && !doctorLeaves.lockAndCheck(user.getId(), DoctorLeaves.visitTimes(reservation, LocalDateTime.now()))
                && userService.lockActiveMember(user.getId());
        CheckInEntity checkIn = CheckInEntity.builder()
                .patientEntity(patient)
                .userEntity(onDuty ? user : null)
                .departmentEntity(department)
                .reservationId(isToday(reservation) ? reservation.getReservationId() : null)
                .checkInDate(LocalDateTime.now())
                .checkInStatus(CheckInStatus.PENDING)
                .checkInComment("예약으로부터 생성된 접수")
                .build();

        return saveCheckIn(checkIn);
    }

    @Transactional
    public CheckInEntity createCheckIn(Long patientNo, Long userId, Long departmentId) {
        return createCheckIn(patientNo, userId, departmentId, null, false);
    }

    @Transactional
    public CheckInEntity createCheckIn(Long patientNo, Long userId, Long departmentId, Long reservationId) {
        return createCheckIn(patientNo, userId, departmentId, reservationId, false);
    }

    @Transactional
    public CheckInEntity createCheckIn(Long patientNo, Long userId, Long departmentId, Long reservationId,
                                       boolean assignedAutomatically) {
        if (departmentId == null) {
            throw new BusinessException("진료과는 필수입니다.");
        }
        ReservationEntity reservation = reservationId != null
                ? requireConnectableReservation(reservationId, patientNo, departmentId) : null;
        PatientEntity patient = patientService.getPatientInInstitution(patientNo);
        UserEntity user = userId != null ? userService.getMemberOfCurrentInstitution(userId) : null;
        if (user != null && user.getRole() != RoleType.DOCTOR) {
            throw new BusinessException("담당의는 의사만 지정할 수 있습니다.");
        }
        DepartmentEntity department = departmentService.getDepartmentById(departmentId);
        LocalDate day = LocalDate.now();
        if (checkInRepository.existsActiveByPatientDayAndDepartment(patientNo, day, departmentId)) {
            throw new DuplicateException("이미 같은 날 같은 진료과로 접수된 환자입니다.");
        }

        CheckInEntity checkIn = CheckInEntity.builder()
                .patientEntity(patient)
                .userEntity(user != null && isPresent(user, reservation, assignedAutomatically) ? user : null)
                .departmentEntity(department)
                .reservationId(reservationId)
                .checkInDate(LocalDateTime.now())
                .checkInStatus(CheckInStatus.PENDING)
                .build();

        return saveCheckIn(checkIn);
    }

    private boolean isPresent(UserEntity doctor, ReservationEntity reservation, boolean assignedAutomatically) {
        LocalDateTime now = LocalDateTime.now();
        List<LocalDateTime> times = reservation != null ? DoctorLeaves.visitTimes(reservation, now) : List.of(now);
        if (assignedAutomatically) {
            UserEntity reserved = reservation != null ? reservation.getUserEntity() : null;
            Set<Long> doctorIds = Stream.of(doctor, reserved)
                    .filter(user -> user != null && user.getRole() == RoleType.DOCTOR)
                    .map(UserEntity::getId)
                    .collect(Collectors.toSet());
            return !doctorLeaves.lockAndCheck(doctorIds, times) && userService.lockActiveMember(doctor.getId());
        }
        if (doctorLeaves.lockAndCheck(doctor.getId(), times)) {
            throw new BusinessException("휴진 중인 의사는 담당의로 고를 수 없습니다. 다른 의사를 고르거나 담당의를 비워 두세요.");
        }
        userService.requireActiveMember(doctor.getId());
        return true;
    }

    public boolean hasActiveCheckInFor(Long reservationId) {
        return checkInRepository.existsActiveByReservation(reservationId, TenantContext.requireTenantId());
    }

    public void requireReservationCancellable(Long reservationId) {
        requireNoTreatment(checkInRepository.findTreatmentStatusesByReservation(reservationId, TenantContext.requireTenantId()),
                "예약을 취소할 수 없습니다.");
        if (hasActiveCheckInFor(reservationId)) {
            throw new BusinessException("연결된 접수를 먼저 취소해 주세요");
        }
    }

    public void requireReservationMovable(Long reservationId) {
        requireNoTreatment(checkInRepository.findTreatmentStatusesByReservation(reservationId, TenantContext.requireTenantId()),
                "예약을 다른 날로 바꿀 수 없습니다.");
        if (hasActiveCheckInFor(reservationId)) {
            throw new BusinessException("이미 접수된 예약은 다른 날로 바꿀 수 없습니다. 접수를 먼저 취소해 주세요.");
        }
    }

    private static void requireNoTreatment(List<TreatmentStatus> treatments, String refusal) {
        if (treatments.isEmpty()) {
            return;
        }
        String reason = treatments.contains(TreatmentStatus.COMPLETED) ? "진료가 끝나 "
                : treatments.contains(TreatmentStatus.IN_PROGRESS) ? "진료가 시작돼 " : "진료 기록이 있어 ";
        throw new BusinessException(reason + refusal);
    }

    private static boolean isToday(ReservationEntity reservation) {
        return reservation.getReservationDate().toLocalDate().equals(LocalDate.now());
    }

    private ReservationEntity requireConnectableReservation(Long reservationId, Long patientNo, Long departmentId) {
        ReservationEntity reservation = reservationRepository
                .findByIdAndInttCdForUpdate(reservationId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("예약을 찾을 수 없습니다. ID: " + reservationId));
        if (!reservation.getPatientEntity().getPatientNoValue().equals(patientNo)) {
            throw new BusinessException("다른 환자의 예약은 접수에 연결할 수 없습니다.");
        }
        if (!reservation.isConfirmed()) {
            throw new BusinessException("확인된 예약만 접수에 연결할 수 있습니다.");
        }
        if (!isToday(reservation)) {
            throw new BusinessException("오늘 예약만 접수에 연결할 수 있습니다.");
        }
        UserEntity reserved = reservation.getUserEntity();
        if (reserved != null && reserved.getRole() == RoleType.DOCTOR && reserved.getDepartment() != null
                && !reserved.getDepartment().getId().equals(departmentId)) {
            throw new BusinessException("예약한 진료과와 접수하는 진료과가 다릅니다.");
        }
        if (hasActiveCheckInFor(reservationId)) {
            throw new BusinessException("이미 접수된 예약입니다.");
        }
        return reservation;
    }

    public List<CheckInEntity> getCheckInsByPatientNo(Long patientNo) {
        patientService.getPatientInInstitution(patientNo);
        return checkInRepository.findByPatientNoAndInttCd(patientNo, TenantContext.requireTenantId());
    }

    @Transactional
    public CheckInEntity completeCheckIn(Long checkInId) {
        CheckInEntity checkIn = getCheckInForStatusChange(checkInId);
        if (checkIn.getCheckInStatus() == CheckInStatus.COMPLETED) {
            throw new BusinessException("이미 완료된 접수입니다.");
        }
        if (checkIn.getCheckInStatus() == CheckInStatus.CANCELLED) {
            throw new BusinessException("취소된 접수는 완료할 수 없습니다.");
        }
        if (checkIn.getUserEntity() == null || checkIn.getUserEntity().getRole() != RoleType.DOCTOR) {
            throw new BusinessException("담당 의사가 배정되지 않은 접수는 완료할 수 없습니다.");
        }
        checkIn.complete();
        return checkInRepository.save(checkIn);
    }

    @Transactional
    public CheckInEntity cancelCheckIn(Long checkInId) {
        CheckInEntity checkIn = getCheckInForStatusChange(checkInId);
        if (checkIn.getCheckInStatus() == CheckInStatus.CANCELLED) {
            throw new BusinessException("이미 취소된 접수입니다.");
        }
        requireNoTreatment(checkInRepository.findTreatmentStatusesByCheckIn(checkInId), "접수를 취소할 수 없습니다.");
        checkIn.cancel();
        return checkInRepository.save(checkIn);
    }

    @Transactional
    public CheckInEntity lockCheckInForTreatment(Long checkInId) {
        return getCheckInForStatusChange(checkInId);
    }

    private CheckInEntity getCheckInForStatusChange(Long checkInId) {
        CheckInEntity checkIn = checkInRepository.findByCheckInIdAndInttCdForUpdate(checkInId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("접수를 찾을 수 없습니다. ID: " + checkInId));
        Hibernate.initialize(checkIn.getPatientEntity());
        Hibernate.initialize(checkIn.getUserEntity());
        Hibernate.initialize(checkIn.getDepartmentEntity());
        return checkIn;
    }

    private void recordFirstAssignment(CheckInEntity checkIn) {
        String institution = checkIn.getInttCd() != null ? checkIn.getInttCd() : checkIn.getPatientEntity().getInttCd();
        if (institution == null) {
            return;
        }
        Long doctorId = checkIn.getUserEntity() != null && checkIn.getUserEntity().getRole() == RoleType.DOCTOR
                ? checkIn.getUserEntity().getId()
                : null;
        historyRepository.save(new CheckInAssignmentHistoryEntity(institution, checkIn.getCheckInId(), doctorId, null,
                doctorId != null ? AssignmentAction.ASSIGNED : AssignmentAction.WAITING));
    }

    private CheckInEntity saveCheckIn(CheckInEntity checkIn) {
        try {
            CheckInEntity saved = checkInRepository.saveAndFlush(checkIn);
            recordFirstAssignment(saved);
            assignmentNotifier.notifyAssignment(saved);
            return saved;
        } catch (DataIntegrityViolationException exception) {
            throw new DuplicateException("이미 같은 날 같은 진료과로 접수된 환자입니다.", exception);
        }
    }
}
