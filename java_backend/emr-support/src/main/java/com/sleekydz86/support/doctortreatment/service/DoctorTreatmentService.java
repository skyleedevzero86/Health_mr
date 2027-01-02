package com.sleekydz86.support.doctortreatment.service;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.checkin.service.DoctorLeaves;
import com.sleekydz86.domain.common.tenant.TenantGuard;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.doctortreatment.dto.*;
import com.sleekydz86.support.doctortreatment.entity.DoctorTreatmentEntity;
import com.sleekydz86.support.doctortreatment.repository.DoctorTreatmentRepository;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class DoctorTreatmentService {

    private final DoctorTreatmentRepository doctorTreatmentRepository;
    private final PatientRepository patientRepository;
    private final UserMembershipQuery members;
    private final UserService userService;
    private final DoctorLeaves doctorLeaves;
    private final AuditService auditService;

    @Transactional
    public DoctorTreatmentResponse registerDoctorTreatment(DoctorTreatmentRegisterRequest request) {

        if (request.getDoctorTreatmentStart() == null || request.getDoctorTreatmentEnd() == null) {
            throw new BusinessException("진료 시작 시간과 종료 시간은 필수입니다.");
        }
        if (request.getDoctorTreatmentEnd().isBefore(request.getDoctorTreatmentStart()) ||
                request.getDoctorTreatmentEnd().isEqual(request.getDoctorTreatmentStart())) {
            throw new BusinessException("종료 시간은 시작 시간 이후여야 합니다.");
        }

        PatientEntity patient = TenantGuard.requireOwned(patientRepository.findByPatientNo(request.getPatientNo()).orElse(null), "환자를 찾을 수 없습니다.");

        UserEntity doctor = members.requireMember(request.getUserId());
        if (doctor.getRole() == RoleType.DOCTOR
                && doctorLeaves.lockAndCheck(doctor.getId(), List.of(request.getDoctorTreatmentStart()))) {
            throw new BusinessException("진료 시각에 휴진인 의사는 담당의로 지정할 수 없습니다. 다른 의사를 골라 주세요.");
        }
        userService.requireActiveMember(doctor.getId());

        DoctorTreatmentEntity entity = DoctorTreatmentEntity.builder()
                .patientEntity(patient)
                .userEntity(doctor)
                .doctorTreatmentStart(request.getDoctorTreatmentStart())
                .doctorTreatmentEnd(request.getDoctorTreatmentEnd())
                .build();

        DoctorTreatmentEntity saved = doctorTreatmentRepository.save(entity);
        return toResponse(saved);
    }

    @Transactional
    public DoctorTreatmentResponse readDoctorTreatment(Long readerId, Long doctorTreatmentId, String reason) {
        DoctorTreatmentResponse response = getDoctorTreatment(doctorTreatmentId);
        auditService.logRead(readerId, "DoctorTreatment", String.valueOf(doctorTreatmentId), reason);
        return response;
    }

    @Transactional
    public List<DoctorTreatmentResponse> readDoctorTreatmentsByDoctor(Long readerId, Long doctorId, String reason) {
        List<DoctorTreatmentResponse> responses = getDoctorTreatmentsByDoctor(doctorId);
        auditService.logRead(readerId, "DoctorTreatment", "doctor:" + doctorId, reason);
        return responses;
    }

    @Transactional
    public List<DoctorTreatmentResponse> readDoctorTreatmentsByPatient(Long readerId, Long patientNo, String reason) {
        List<DoctorTreatmentResponse> responses = getDoctorTreatmentsByPatient(patientNo);
        auditService.logRead(readerId, "DoctorTreatment", "patient:" + patientNo, reason);
        return responses;
    }

    @Transactional
    public List<DoctorTreatmentResponse> readDoctorTreatmentsByPeriod(
            Long readerId, Long doctorId, LocalDateTime start, LocalDateTime end, String reason) {
        List<DoctorTreatmentResponse> responses = getDoctorTreatmentsByPeriod(doctorId, start, end);
        auditService.logRead(readerId, "DoctorTreatment", "doctor:" + doctorId + ":" + start + "~" + end, reason);
        return responses;
    }

    public DoctorTreatmentResponse getDoctorTreatment(Long doctorTreatmentId) {
        DoctorTreatmentEntity entity = TenantGuard.requireOwned(doctorTreatmentRepository.findByDoctorTreatmentId(doctorTreatmentId).orElse(null), "의사 진료 정보를 찾을 수 없습니다.");
        return toResponse(entity);
    }

    public List<DoctorTreatmentResponse> getDoctorTreatmentsByDoctor(Long userId) {
        List<DoctorTreatmentEntity> entities = doctorTreatmentRepository.findByUserEntity_IdAndInttCd(userId, TenantContext.requireTenantId());
        return entities.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    public List<DoctorTreatmentResponse> getDoctorTreatmentsByPatient(Long patientNo) {
        List<DoctorTreatmentEntity> entities = doctorTreatmentRepository.findByPatientEntity_PatientNoAndInttCd(patientNo, TenantContext.requireTenantId());
        return entities.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    public List<DoctorTreatmentResponse> getDoctorTreatmentsByPeriod(
            Long userId, LocalDateTime start, LocalDateTime end) {
        List<DoctorTreatmentEntity> entities = doctorTreatmentRepository
                .findByUserEntity_IdAndDoctorTreatmentStartBetweenAndInttCd(userId, start, end, TenantContext.requireTenantId());
        return entities.stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public DoctorTreatmentResponse updateDoctorTreatment(
            Long doctorTreatmentId, DoctorTreatmentUpdateRequest request) {
        DoctorTreatmentEntity existing = TenantGuard.requireOwned(doctorTreatmentRepository.findByDoctorTreatmentId(doctorTreatmentId).orElse(null), "의사 진료 정보를 찾을 수 없습니다.");

        LocalDateTime start = request.getDoctorTreatmentStart() != null
                ? request.getDoctorTreatmentStart()
                : existing.getDoctorTreatmentStart();
        LocalDateTime end = request.getDoctorTreatmentEnd() != null
                ? request.getDoctorTreatmentEnd()
                : existing.getDoctorTreatmentEnd();

        if (end.isBefore(start) || end.isEqual(start)) {
            throw new BusinessException("종료 시간은 시작 시간 이후여야 합니다.");
        }

        DoctorTreatmentEntity updated = DoctorTreatmentEntity.builder()
                .doctorTreatmentId(existing.getDoctorTreatmentId())
                .patientEntity(existing.getPatientEntity())
                .userEntity(existing.getUserEntity())
                .doctorTreatmentStart(start)
                .doctorTreatmentEnd(end)
                .build();
        updated.setInttCd(existing.getInttCd());
        updated.setCreatedDate(existing.getCreatedDate());

        DoctorTreatmentEntity saved = doctorTreatmentRepository.save(updated);
        return toResponse(saved);
    }

    @Transactional
    public void deleteDoctorTreatment(Long doctorTreatmentId) {
        DoctorTreatmentEntity entity = TenantGuard.requireOwned(doctorTreatmentRepository.findByDoctorTreatmentId(doctorTreatmentId).orElse(null), "의사 진료 정보를 찾을 수 없습니다.");
        doctorTreatmentRepository.delete(entity);
    }

    public Long calculateTreatmentDuration(LocalDateTime start, LocalDateTime end) {
        if (end.isBefore(start)) {
            throw new BusinessException("종료 시간은 시작 시간 이후여야 합니다.");
        }
        Duration duration = Duration.between(start, end);
        return duration.toMinutes();
    }

    public DoctorTreatmentStatisticsResponse getDoctorTreatmentStatistics(
            Long userId, LocalDateTime start, LocalDateTime end) {

        UserEntity doctor = members.requireMember(userId);

        List<DoctorTreatmentEntity> treatments = doctorTreatmentRepository
                .findByUserEntity_IdAndDoctorTreatmentStartBetweenAndInttCd(userId, start, end, TenantContext.requireTenantId());

        Long totalTreatments = (long) treatments.size();

        Long totalDuration = treatments.stream()
                .mapToLong(t -> calculateTreatmentDuration(t.getDoctorTreatmentStart(), t.getDoctorTreatmentEnd()))
                .sum();

        Double averageDuration = totalTreatments > 0
                ? (double) totalDuration / totalTreatments
                : 0.0;

        Map<LocalDate, List<DoctorTreatmentEntity>> dailyMap = treatments.stream()
                .collect(Collectors.groupingBy(t -> t.getDoctorTreatmentStart().toLocalDate()));

        List<DailyStatistics> dailyStatistics = dailyMap.entrySet().stream()
                .map(entry -> {
                    LocalDate date = entry.getKey();
                    List<DoctorTreatmentEntity> dayTreatments = entry.getValue();
                    Long count = (long) dayTreatments.size();
                    Long dayTotalDuration = dayTreatments.stream()
                            .mapToLong(t -> calculateTreatmentDuration(t.getDoctorTreatmentStart(), t.getDoctorTreatmentEnd()))
                            .sum();
                    return new DailyStatistics(date, count, dayTotalDuration);
                })
                .sorted((a, b) -> a.getDate().compareTo(b.getDate()))
                .collect(Collectors.toList());

        return new DoctorTreatmentStatisticsResponse(
                userId,
                doctor.getName(),
                totalTreatments,
                totalDuration,
                averageDuration,
                dailyStatistics
        );
    }

    private DoctorTreatmentResponse toResponse(DoctorTreatmentEntity entity) {
        PatientEntity patient = entity.getPatientEntity();
        UserEntity doctor = entity.getUserEntity();
        Long duration = calculateTreatmentDuration(
                entity.getDoctorTreatmentStart(),
                entity.getDoctorTreatmentEnd()
        );

        return new DoctorTreatmentResponse(
                entity.getDoctorTreatmentId(),
                patient.getPatientNo().getValue(),
                patient.getPatientName(),
                doctor.getId(),
                doctor.getName(),
                entity.getDoctorTreatmentStart(),
                entity.getDoctorTreatmentEnd(),
                duration
        );
    }
}