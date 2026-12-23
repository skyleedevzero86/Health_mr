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
import com.sleekydz86.emrclinical.types.CheckInStatus;
import com.sleekydz86.core.audit.service.AuditService;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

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
                && doctorAssigner.isOnDuty(TenantContext.requireTenantId(), user.getId());
        CheckInEntity checkIn = CheckInEntity.builder()
                .patientEntity(patient)
                .userEntity(onDuty ? user : null)
                .departmentEntity(department)
                .checkInDate(LocalDateTime.now())
                .checkInStatus(CheckInStatus.PENDING)
                .checkInComment("예약으로부터 생성된 접수")
                .build();

        return saveCheckIn(checkIn);
    }

    @Transactional
    public CheckInEntity createCheckIn(Long patientNo, Long userId, Long departmentId) {
        if (departmentId == null) {
            throw new BusinessException("진료과는 필수입니다.");
        }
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
                .userEntity(user)
                .departmentEntity(department)
                .checkInDate(LocalDateTime.now())
                .checkInStatus(CheckInStatus.PENDING)
                .build();

        return saveCheckIn(checkIn);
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
        if (checkIn.getCheckInStatus() == CheckInStatus.COMPLETED) {
            throw new BusinessException("완료된 접수는 취소할 수 없습니다.");
        }
        checkIn.cancel();
        return checkInRepository.save(checkIn);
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
