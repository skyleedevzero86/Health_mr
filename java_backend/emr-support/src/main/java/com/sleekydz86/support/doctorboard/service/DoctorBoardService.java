package com.sleekydz86.support.doctorboard.service;

import com.sleekydz86.core.security.masking.util.DataMaskingUtil;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.service.VisitSummaryService;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.support.attendance.dto.StaffStatusResponse;
import com.sleekydz86.support.attendance.service.StaffAvailability;
import com.sleekydz86.support.attendance.service.StaffStatusService;
import com.sleekydz86.support.doctorboard.dto.DoctorBoardResponse;
import com.sleekydz86.support.examination.journal.repository.ExaminationResultRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DoctorBoardService {

    private final StaffStatusService staffStatusService;
    private final VisitSummaryService visitSummaryService;
    private final TreatmentRepository treatmentRepository;
    private final ExaminationResultRepository examinationResultRepository;

    public DoctorBoardResponse getBoard(Long requesterId) {
        String institution = TenantContext.requireTenantId();
        LocalDate today = LocalDate.now();
        List<TreatmentEntity> treatments = treatmentRepository.findWaitingByInstitution(institution,
                List.of(TreatmentStatus.PENDING, TreatmentStatus.IN_PROGRESS),
                today.atStartOfDay(), today.plusDays(1).atStartOfDay());
        List<Long> inProgress = treatments.stream()
                .filter(treatment -> treatment.getTreatmentStatus() == TreatmentStatus.IN_PROGRESS)
                .map(TreatmentEntity::getTreatmentId)
                .toList();
        Set<Long> withResult = inProgress.isEmpty() ? Set.of()
                : new HashSet<>(examinationResultRepository.findTreatmentIdsWithResult(institution, inProgress));
        Map<Long, List<TreatmentEntity>> byDoctor = treatments.stream()
                .filter(treatment -> treatment.getTreatmentDoc() != null)
                .collect(Collectors.groupingBy(treatment -> treatment.getTreatmentDoc().getId()));
        List<DoctorBoardResponse.Doctor> doctors = new ArrayList<>();
        for (StaffStatusResponse staff : staffStatusService.getAttendanceStatuses(requesterId)) {
            if (RoleType.DOCTOR.name().equals(staff.role())) {
                List<TreatmentEntity> own = byDoctor.remove(staff.userId());
                doctors.add(toResponse(staff.userId(), staff.name(), staff.departmentName(),
                        StaffAvailability.valueOf(staff.status()), own == null ? List.of() : own, withResult));
            }
        }
        byDoctor.values().forEach(left -> {
            UserEntity doctor = left.get(0).getTreatmentDoc();
            doctors.add(toResponse(doctor.getId(), doctor.getName(),
                    doctor.getDepartment() == null ? null : doctor.getDepartment().getName(),
                    StaffAvailability.NEEDS_CHECK, left, withResult));
        });
        return new DoctorBoardResponse(visitSummaryService.todayByDepartment(), doctors);
    }

    private static DoctorBoardResponse.Doctor toResponse(Long doctorId, String doctorName, String departmentName,
            StaffAvailability availability, List<TreatmentEntity> treatments, Set<Long> withResult) {
        List<DoctorBoardResponse.Patient> waiting = treatments.stream()
                .filter(treatment -> treatment.getTreatmentStatus() == TreatmentStatus.PENDING)
                .map(DoctorBoardService::toPatient)
                .toList();
        List<DoctorBoardResponse.Patient> resultWaiting = treatments.stream()
                .filter(treatment -> withResult.contains(treatment.getTreatmentId()))
                .map(DoctorBoardService::toPatient)
                .toList();
        int inTreatment = treatments.size() - waiting.size() - resultWaiting.size();
        return new DoctorBoardResponse.Doctor(doctorId, doctorName, departmentName,
                stateOf(availability, inTreatment), inTreatment, waiting, resultWaiting);
    }

    private static DoctorBoardResponse.Patient toPatient(TreatmentEntity treatment) {
        String name = treatment.getPatientEntity() == null ? null
                : DataMaskingUtil.maskName(treatment.getPatientEntity().getPatientName());
        return new DoctorBoardResponse.Patient(treatment.getTreatmentId(), name, treatment.getCalledAt() != null);
    }

    private static String stateOf(StaffAvailability availability, int inTreatment) {
        return switch (availability) {
            case OFF_DUTY -> "퇴근";
            case NOT_STARTED -> "출근 전";
            case NEEDS_CHECK -> "확인";
            case IN_TREATMENT, WORKING -> inTreatment > 0 ? "진찰" : "대기";
            case AWAY -> inTreatment > 0 ? "진찰" : "부재";
            case MEAL -> inTreatment > 0 ? "진찰" : "식사";
            case EDUCATION -> inTreatment > 0 ? "진찰" : "교육";
            case FIELD_WORK -> inTreatment > 0 ? "진찰" : "출장";
        };
    }
}
