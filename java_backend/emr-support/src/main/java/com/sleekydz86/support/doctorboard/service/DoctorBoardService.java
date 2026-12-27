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
import com.sleekydz86.support.examination.entity.ExaminationEntity;
import com.sleekydz86.support.examination.entity.ExaminationScheduleEntity;
import com.sleekydz86.support.examination.journal.repository.ExaminationResultRepository;
import com.sleekydz86.support.examination.journal.repository.ExaminationScheduleRepository;
import com.sleekydz86.support.examination.repository.ExaminationJournalRepository;
import com.sleekydz86.support.examination.repository.ExaminationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DoctorBoardService {

    private final StaffStatusService staffStatusService;
    private final VisitSummaryService visitSummaryService;
    private final TreatmentRepository treatmentRepository;
    private final ExaminationResultRepository examinationResultRepository;
    private final ExaminationRepository examinationRepository;
    private final ExaminationScheduleRepository examinationScheduleRepository;
    private final ExaminationJournalRepository examinationJournalRepository;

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
        return new DoctorBoardResponse(visitSummaryService.todayByDepartment(), doctors, toExams(institution, today));
    }

    private List<DoctorBoardResponse.Exam> toExams(String institution, LocalDate today) {
        List<ExaminationScheduleEntity> schedules = examinationScheduleRepository.findForBoard(institution, today);
        List<Long> treatmentIds = schedules.stream()
                .map(schedule -> schedule.getTreatmentEntity().getTreatmentId())
                .distinct()
                .toList();
        Set<ExamKey> performed = treatmentIds.isEmpty() ? Set.of()
                : examinationJournalRepository.findForBoard(institution, treatmentIds).stream()
                        .filter(journal -> isOnOrAfter(dateOf(journal.getExaminationTime(), journal.getCreatedDate()), today))
                        .map(journal -> new ExamKey(journal.getTreatmentEntity().getTreatmentId(),
                                journal.getExaminationEntity().getExaminationId()))
                        .collect(Collectors.toSet());
        Set<ExamKey> reported = treatmentIds.isEmpty() ? Set.of()
                : examinationResultRepository.findForBoard(institution, treatmentIds).stream()
                        .filter(result -> isOnOrAfter(result.getExaminationDate() != null ? result.getExaminationDate()
                                : dateOf(null, result.getCreatedDate()), today))
                        .map(result -> new ExamKey(result.getTreatmentEntity().getTreatmentId(),
                                result.getExaminationEntity().getExaminationId()))
                        .collect(Collectors.toSet());
        Map<ExamKey, ExaminationScheduleEntity> open = schedules.stream()
                .filter(schedule -> !reported.contains(keyOf(schedule)))
                .collect(Collectors.toMap(DoctorBoardService::keyOf, schedule -> schedule,
                        (first, duplicate) -> first, java.util.LinkedHashMap::new));
        Map<String, List<ExaminationEntity>> items = Stream.concat(
                        examinationRepository.findAllByInttCd(institution).stream(),
                        schedules.stream().map(ExaminationScheduleEntity::getExaminationEntity))
                .collect(Collectors.groupingBy(DoctorBoardService::typeOf, TreeMap::new, Collectors.toList()));
        return items.entrySet().stream()
                .map(entry -> {
                    List<ExaminationScheduleEntity> ofType = open.values().stream()
                            .filter(schedule -> typeOf(schedule.getExaminationEntity()).equals(entry.getKey()))
                            .toList();
                    return new DoctorBoardResponse.Exam(entry.getKey(),
                            entry.getValue().stream()
                                    .map(ExaminationEntity::getExaminationLocation)
                                    .filter(Objects::nonNull)
                                    .filter(location -> !location.isBlank())
                                    .distinct()
                                    .toList(),
                            ofType.stream()
                                    .filter(schedule -> !performed.contains(keyOf(schedule)))
                                    .map(DoctorBoardService::toExamPatient)
                                    .toList(),
                            ofType.stream()
                                    .filter(schedule -> performed.contains(keyOf(schedule)))
                                    .map(DoctorBoardService::toExamPatient)
                                    .toList());
                })
                .toList();
    }

    private record ExamKey(Long treatmentId, Long examinationId) {
    }

    private static ExamKey keyOf(ExaminationScheduleEntity schedule) {
        return new ExamKey(schedule.getTreatmentEntity().getTreatmentId(),
                schedule.getExaminationEntity().getExaminationId());
    }

    private static LocalDate dateOf(LocalDateTime recorded, LocalDateTime created) {
        LocalDateTime when = recorded != null ? recorded : created;
        return when == null ? null : when.toLocalDate();
    }

    private static boolean isOnOrAfter(LocalDate date, LocalDate day) {
        return date != null && !date.isBefore(day);
    }

    private static String typeOf(ExaminationEntity item) {
        String type = item.getExaminationType();
        return type == null || type.isBlank() ? "종류 없음" : type.strip();
    }

    private static DoctorBoardResponse.ExamPatient toExamPatient(ExaminationScheduleEntity schedule) {
        return new DoctorBoardResponse.ExamPatient(schedule.getExaminationScheduleId(),
                DataMaskingUtil.maskName(schedule.getPatientEntity().getPatientName()));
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
