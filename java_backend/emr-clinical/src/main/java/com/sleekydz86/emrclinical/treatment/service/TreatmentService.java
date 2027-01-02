package com.sleekydz86.emrclinical.treatment.service;

import com.sleekydz86.core.common.time.DayEnd;
import com.sleekydz86.emrclinical.checkin.service.DoctorLeaves;
import com.sleekydz86.domain.common.page.RowChunks;
import com.sleekydz86.domain.common.page.StablePage;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentExportRow;
import com.sleekydz86.domain.common.tenant.CancelReason;
import com.sleekydz86.domain.common.tenant.MedicalActGuard;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.notification.service.NotificationDraft;
import com.sleekydz86.domain.notification.service.NotificationPublisher;
import com.sleekydz86.domain.notification.type.NotificationType;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.core.clinical.TreatmentPaymentGuard;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.event.domain.TreatmentCancelledEvent;
import com.sleekydz86.core.event.domain.TreatmentCompletedEvent;
import com.sleekydz86.core.event.domain.TreatmentCreatedEvent;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.domain.common.service.BaseService;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.service.DepartmentService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.service.CheckInService;
import com.sleekydz86.emrclinical.reservation.service.ReservationService;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCompleteRequest;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentWaitingResponse;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCreateRequest;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentUpdateRequest;
import com.sleekydz86.emrclinical.treatment.emergency.EmergencyTreatmentEntity;
import com.sleekydz86.emrclinical.treatment.emergency.EmergencyTreatmentRepository;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.inpatient.InTreatmentEntity;
import com.sleekydz86.emrclinical.treatment.inpatient.InTreatmentRepository;
import com.sleekydz86.emrclinical.treatment.notification.TreatmentNotificationService;
import com.sleekydz86.emrclinical.treatment.outpatient.OutTreatmentEntity;
import com.sleekydz86.emrclinical.treatment.outpatient.OutTreatmentRepository;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import com.sleekydz86.core.audit.service.AuditService;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.List;
import java.util.function.Consumer;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TreatmentService implements BaseService<TreatmentEntity, Long> {

    private final TreatmentRepository treatmentRepository;
    private final CheckInService checkInService;
    private final PatientService patientService;
    private final UserService userService;
    private final DepartmentService departmentService;
    private final ReservationService reservationService;
    private final EventPublisher eventPublisher;
    private final OutTreatmentRepository outTreatmentRepository;
    private final InTreatmentRepository inTreatmentRepository;
    private final EmergencyTreatmentRepository emergencyTreatmentRepository;
    private final TreatmentNotificationService treatmentNotificationService;
    private final ObjectProvider<TreatmentPaymentGuard> treatmentPaymentGuard;
    private final AuditService auditService;
    private final NotificationPublisher notificationPublisher;
    private final DoctorLeaves doctorLeaves;

    @Value("${clinical.integration.auto-complete-reservation-on-treatment-complete:true}")
    private boolean autoCompleteReservationOnTreatmentComplete;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private List<ClinicalCancelListener> cancelListeners = List.of();

    @Transactional
    public TreatmentEntity createTreatment(TreatmentCreateRequest request) {

        if (request.getCheckInId() == null) {
            throw new BusinessException("접수는 필수입니다.");
        }

        CheckInEntity checkIn = checkInService.lockCheckInForTreatment(request.getCheckInId());
        if (checkIn.getCheckInStatus() != CheckInStatus.COMPLETED) {
            throw new BusinessException("완료된 접수만 진료를 생성할 수 있습니다.");
        }

        List<TreatmentEntity> existingTreatments = treatmentRepository.findByCheckInEntity_CheckInId(
                checkIn.getCheckInId());
        if (!existingTreatments.isEmpty()) {
            throw new DuplicateException("이미 해당 접수로 생성된 진료가 있습니다.");
        }

        PatientEntity patient = checkIn.getPatientEntity();
        if (patient == null) {
            throw new BusinessException("환자 정보는 필수입니다.");
        }
        if (request.getPatientNo() != null && !request.getPatientNo().equals(patient.getPatientNoValue())) {
            throw new BusinessException("접수 환자와 요청 환자가 다릅니다.");
        }

        DepartmentEntity department = checkIn.getDepartmentEntity();
        if (department == null) {
            throw new BusinessException("접수 진료과가 없습니다.");
        }
        if (request.getDepartmentId() != null && !request.getDepartmentId().equals(department.getId())) {
            throw new BusinessException("접수 진료과와 다릅니다.");
        }

        UserEntity doctor = resolveDoctor(request.getDoctorId());
        requireDoctorPresent(doctor, LocalDateTime.now());

        TreatmentEntity treatment = TreatmentEntity.builder()
                .treatmentType(request.getTreatmentType())
                .treatmentDate(LocalDateTime.now())
                .treatmentStatus(TreatmentStatus.PENDING)
                .treatmentDoc(doctor)
                .departmentEntity(department)
                .treatmentDept(department.getName())
                .checkInEntity(checkIn)
                .patientEntity(patient)
                .build();

        TreatmentEntity saved;
        try {
            saved = treatmentRepository.saveAndFlush(treatment);
        } catch (DataIntegrityViolationException exception) {
            throw new DuplicateException("이미 해당 접수로 생성된 진료가 있습니다.", exception);
        }

        createTreatmentTypeEntity(saved, request.getTreatmentType(), checkIn);

        eventPublisher.publish(new TreatmentCreatedEvent(
                saved.getTreatmentId(),
                patient.getPatientNoValue(),
                patient.getPatientName(),
                saved.getTreatmentType().name(),
                saved.getTreatmentDate()
        ));

        return saved;
    }

    private void createTreatmentTypeEntity(TreatmentEntity treatment, TreatmentType type, CheckInEntity checkIn) {
        TreatmentEntity persisted = treatmentRepository.getReferenceById(treatment.getTreatmentId());
        switch (type) {
            case OUTPATIENT:
                OutTreatmentEntity outTreatment = new OutTreatmentEntity();
                outTreatment.setTreatmentId(persisted);
                outTreatment.setCheckInEntity(checkIn);
                outTreatment.setTreatmentStatus(TreatmentStatus.PENDING);
                outTreatmentRepository.save(outTreatment);
                break;
            case INPATIENT:
                InTreatmentEntity inTreatment = new InTreatmentEntity();
                inTreatment.setTreatmentId(persisted);
                inTreatment.setCheckInEntity(checkIn);
                inTreatment.setTreatmentStatus(TreatmentStatus.PENDING);
                inTreatmentRepository.save(inTreatment);
                break;
            case EMERGENCY:
                EmergencyTreatmentEntity emergencyTreatment = new EmergencyTreatmentEntity();
                emergencyTreatment.setTreatmentId(persisted);
                emergencyTreatment.setCheckInEntity(checkIn);
                emergencyTreatment.setTreatmentStatus(TreatmentStatus.PENDING);
                emergencyTreatmentRepository.save(emergencyTreatment);
                break;
        }
    }

    @Transactional
    public TreatmentEntity readTreatmentById(Long userId, Long treatmentId, String reason) {
        TreatmentEntity treatment = getTreatmentById(treatmentId);
        auditService.logRead(userId, "Treatment", String.valueOf(treatmentId), reason);
        return treatment;
    }

    @Transactional
    public TreatmentEntity readTreatmentByCheckInId(Long userId, Long checkInId, String reason) {
        TreatmentEntity treatment = getTreatmentByCheckInId(checkInId);
        auditService.logRead(userId, "Treatment", String.valueOf(treatment.getTreatmentId()), reason);
        return treatment;
    }

    @Transactional
    public Page<TreatmentEntity> readTreatmentsByPatientNo(Long userId, Long patientNo, Pageable pageable, String reason) {
        Page<TreatmentEntity> treatments = getTreatmentsByPatientNo(patientNo, pageable);
        auditService.logRead(userId, "Treatment", "patient:" + patientNo, reason);
        return treatments;
    }

    @Transactional
    public Page<TreatmentEntity> readTreatmentsByDoctor(Long userId, Long doctorId, Pageable pageable, String reason) {
        Page<TreatmentEntity> treatments = getTreatmentsByDoctor(doctorId, pageable);
        auditService.logRead(userId, "Treatment", "doctor:" + doctorId, reason);
        return treatments;
    }

    @Transactional
    public Page<TreatmentEntity> readTreatmentsByType(Long userId, TreatmentType type, Pageable pageable, String reason) {
        Page<TreatmentEntity> treatments = getTreatmentsByType(type, pageable);
        auditService.logRead(userId, "Treatment", "type:" + type, reason);
        return treatments;
    }

    @Transactional
    public Page<TreatmentEntity> readTreatmentsByStatus(Long userId, TreatmentStatus status, Pageable pageable, String reason) {
        Page<TreatmentEntity> treatments = getTreatmentsByStatus(status, pageable);
        auditService.logRead(userId, "Treatment", "status:" + status, reason);
        return treatments;
    }

    @Transactional
    public Page<TreatmentEntity> readAllTreatments(Long userId, Pageable pageable, String reason) {
        Page<TreatmentEntity> treatments = getAllTreatments(pageable);
        auditService.logRead(userId, "Treatment", "all", reason);
        return treatments;
    }

    @Transactional
    public List<TreatmentEntity> readTreatmentsByDateRange(Long userId, LocalDate start, LocalDate end, String reason) {
        List<TreatmentEntity> treatments = getTreatmentsByDateRange(start, end);
        auditService.logRead(userId, "Treatment", "date-range:" + start + "~" + end, reason);
        return treatments;
    }

    @Transactional
    public List<TreatmentEntity> readTodayTreatments(Long userId, String reason) {
        List<TreatmentEntity> treatments = getTodayTreatments();
        auditService.logRead(userId, "Treatment", "today", reason);
        return treatments;
    }

    @Transactional
    public void exportTreatments(Long userId, Long patientNo, Long doctorId, LocalDate startDate, LocalDate endDate,
                                 String reason, Consumer<TreatmentExportRow> sink) {
        String target;
        if (patientNo != null) {
            patientService.getPatientInInstitution(patientNo);
            exportRows(patientNo, null, null, null, sink);
            target = "export:patient:" + patientNo;
        } else if (doctorId != null) {
            userService.getUserInInstitution(doctorId);
            exportRows(null, doctorId, null, null, sink);
            target = "export:doctor:" + doctorId;
        } else if (startDate != null && endDate != null) {
            exportRows(null, null, startDate.atStartOfDay(), DayEnd.of(endDate), sink);
            target = "export:date-range:" + startDate + "~" + endDate;
        } else {
            exportRows(null, null, null, null, sink);
            target = "export:all";
        }
        auditService.logRead(userId, "Treatment", target, reason);
    }

    private void exportRows(Long patientNo, Long doctorId, LocalDateTime start, LocalDateTime end, Consumer<TreatmentExportRow> sink) {
        String institution = TenantContext.requireTenantId();
        RowChunks.forEach(last -> treatmentRepository.findExportRows(institution, patientNo, doctorId, start, end,
                last == null ? 0L : last.treatmentId(), Limit.of(RowChunks.SIZE)), sink);
    }

    public TreatmentEntity getTreatmentById(Long treatmentId) {
        return treatmentRepository.findDetailByIdAndInttCd(treatmentId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("진료를 찾을 수 없습니다. ID: " + treatmentId));
    }

    public List<TreatmentEntity> completedVisits(Long patientNo, Long doctorId, java.time.LocalDate from, java.time.LocalDate to) {
        return treatmentRepository.findCompletedVisits(patientNo, doctorId, TenantContext.requireTenantId(),
                from.atStartOfDay(), to.plusDays(1).atStartOfDay());
    }

    public Page<TreatmentEntity> getTreatmentsByPatientNo(Long patientNo, Pageable pageable) {

        patientService.getPatientInInstitution(patientNo);
        return withPeople(treatmentRepository.findByPatientNoAndInttCd(patientNo, TenantContext.requireTenantId(), stable(pageable)));
    }

    public Page<TreatmentEntity> getTreatmentsByDoctor(Long doctorId, Pageable pageable) {

        userService.getUserInInstitution(doctorId);
        return withPeople(treatmentRepository.findByDoctorIdAndInttCd(doctorId, TenantContext.requireTenantId(), stable(pageable)));
    }


    public Page<TreatmentEntity> getTreatmentsByType(TreatmentType type, Pageable pageable) {
        return withPeople(treatmentRepository.findByTreatmentTypeAndInttCd(type, TenantContext.requireTenantId(), stable(pageable)));
    }

    public Page<TreatmentEntity> getTreatmentsByStatus(TreatmentStatus status, Pageable pageable) {
        return withPeople(treatmentRepository.findByTreatmentStatusAndInttCd(status, TenantContext.requireTenantId(), stable(pageable)));
    }

    public List<TreatmentEntity> getTreatmentsByDateRange(LocalDate start, LocalDate end) {
        LocalDateTime startDateTime = start.atStartOfDay();
        LocalDateTime endDateTime = DayEnd.of(end);
        return withPeople(treatmentRepository.findByPeriodAndInttCd(startDateTime, endDateTime, TenantContext.requireTenantId()));
    }

    public List<TreatmentEntity> getTodayTreatments() {
        return withPeople(treatmentRepository.findByPeriodAndInttCd(LocalDate.now().atStartOfDay(), DayEnd.of(LocalDate.now()), TenantContext.requireTenantId()));
    }

    public TreatmentEntity getTreatmentByCheckInId(Long checkInId) {
        List<TreatmentEntity> treatments = treatmentRepository.findByCheckInIdAndInttCd(checkInId, TenantContext.requireTenantId());
        if (treatments.isEmpty()) {
            throw new NotFoundException("해당 접수에 대한 진료를 찾을 수 없습니다. CheckInId: " + checkInId);
        }
        return treatments.get(0);
    }

    private Page<TreatmentEntity> withPeople(Page<TreatmentEntity> page) {
        withPeople(page.getContent());
        return page;
    }

    private List<TreatmentEntity> withPeople(List<TreatmentEntity> treatments) {
        RowChunks.split(treatments.stream().map(TreatmentEntity::getTreatmentId).toList(), treatmentRepository::loadPeople);
        return treatments;
    }

    private static Pageable stable(Pageable pageable) {
        return StablePage.of(pageable, TreatmentEntity.class, "treatmentId");
    }

    public Page<TreatmentEntity> getAllTreatments(Pageable pageable) {
        return withPeople(treatmentRepository.findByInttCd(TenantContext.requireTenantId(), stable(pageable)));
    }
    public boolean isDoctor(Long userId) {
        return userService.getUserById(userId).getRole() == com.sleekydz86.domain.user.type.RoleType.DOCTOR;
    }

    @Transactional
    public void callPatient(Long treatmentId, Long callerId, boolean ownTreatmentOnly) {
        TreatmentEntity treatment = getTreatmentForUpdate(treatmentId);
        if (ownTreatmentOnly && (treatment.getTreatmentDoc() == null
                || !treatment.getTreatmentDoc().getId().equals(callerId))) {
            throw new com.sleekydz86.core.common.exception.custom.ForbiddenException("본인 진료만 호출할 수 있습니다.");
        }
        if (treatment.getTreatmentStatus() != TreatmentStatus.PENDING) {
            throw new BusinessException("대기 중인 진료만 호출할 수 있습니다.");
        }
        treatment.callPatient();
        treatmentRepository.save(treatment);
        String minute = java.time.LocalDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.MINUTES).toString();
        notificationPublisher.publish(new NotificationDraft(
                TenantContext.requireTenantId(), java.util.Set.of(RoleType.NURSE, RoleType.STAFF), null,
                NotificationType.TREATMENT_CALLED, "진료실 호출", "진료 번호 " + treatmentId + " 환자를 호출했습니다.",
                "TREATMENT", String.valueOf(treatmentId), "CALL:" + treatmentId + ":" + minute));
    }

    public List<TreatmentWaitingResponse> getWaitingBoard() {
        String institution = TenantContext.requireTenantId();
        java.time.LocalDate today = java.time.LocalDate.now();
        List<TreatmentEntity> treatments = treatmentRepository.findWaitingByInstitution(
                institution, List.of(TreatmentStatus.PENDING, TreatmentStatus.IN_PROGRESS),
                today.atStartOfDay(), today.plusDays(1).atStartOfDay());
        java.util.Map<Long, Integer> orderByDoctor = new java.util.HashMap<>();
        List<TreatmentWaitingResponse> result = new java.util.ArrayList<>();
        for (TreatmentEntity t : treatments) {
            Long doctorId = t.getTreatmentDoc() != null ? t.getTreatmentDoc().getId() : null;
            Integer order = null;
            if (t.getTreatmentStatus() == TreatmentStatus.PENDING) {
                order = orderByDoctor.merge(doctorId == null ? -1L : doctorId, 1, Integer::sum);
            }
            boolean inProgress = t.getTreatmentStatus() == TreatmentStatus.IN_PROGRESS;
            result.add(new TreatmentWaitingResponse(
                    t.getTreatmentId(),
                    t.getTreatmentDoc() != null ? t.getTreatmentDoc().getName() : null,
                    t.getDepartmentEntity() != null ? t.getDepartmentEntity().getName() : t.getTreatmentDept(),
                    t.getTreatmentStatus().name(),
                    inProgress ? "진료 중" : "대기",
                    t.getPatientEntity() != null
                            ? com.sleekydz86.core.security.masking.util.DataMaskingUtil.maskName(t.getPatientEntity().getPatientName())
                            : null,
                    order,
                    t.getCalledAt() != null,
                    t.getCalledAt(),
                    t.getTreatmentDate()));
        }
        return result;
    }

    private void runAfterCommit(Runnable action) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            action.run();
                        }
                    });
        } else {
            action.run();
        }
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public TreatmentStatus lockStatus(Long treatmentId) {
        return treatmentRepository.lockStatus(treatmentId, TenantContext.requireTenantId())
                .map(TreatmentStatus::valueOf)
                .orElseThrow(() -> new NotFoundException("진료를 찾을 수 없습니다. ID: " + treatmentId));
    }

    private TreatmentEntity getTreatmentForUpdate(Long treatmentId) {
        return treatmentRepository.findByIdAndInttCdForUpdate(treatmentId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("진료를 찾을 수 없습니다. ID: " + treatmentId));
    }

    @Transactional
    public TreatmentEntity updateTreatment(Long actorId, Long treatmentId, TreatmentUpdateRequest request) {
        MedicalActGuard.requireClinician();
        TreatmentEntity treatment = getTreatmentForUpdate(treatmentId);

        if (treatment.getTreatmentStatus() == TreatmentStatus.COMPLETED) {
            throw new BusinessException("완료된 진료는 수정할 수 없습니다.");
        }

        if (treatment.getTreatmentStatus() == TreatmentStatus.CANCELLED) {
            throw new BusinessException("취소된 진료는 수정할 수 없습니다.");
        }

        boolean handover = request.getDoctorId() != null && !isAssigned(treatment, request.getDoctorId());
        if (!handover || request.getComment() != null || request.getDepartmentId() != null) {
            requireAssigned(treatment, actorId);
        }
        requireLatest(treatment, request.getRevisionNo());

        DepartmentEntity department = null;
        if (request.getDepartmentId() != null) {
            department = departmentService.getDepartmentById(request.getDepartmentId());
        }

        UserEntity doctor = handover ? successor(actorId, treatment, request) : null;
        treatment.update(request.getComment(), department, doctor);

        return treatmentRepository.save(treatment);
    }

    @Transactional
    public void startTreatment(Long treatmentId) {
        MedicalActGuard.requireClinician();
        TreatmentEntity treatment = getTreatmentForUpdate(treatmentId);

        if (treatment.getTreatmentStatus() == TreatmentStatus.IN_PROGRESS) {
            throw new BusinessException("이미 진행 중인 진료입니다.");
        }

        if (treatment.getTreatmentStatus() == TreatmentStatus.COMPLETED) {
            throw new BusinessException("완료된 진료는 시작할 수 없습니다.");
        }

        if (treatment.getTreatmentStatus() == TreatmentStatus.CANCELLED) {
            throw new BusinessException("취소된 진료는 시작할 수 없습니다.");
        }

        treatment.start();
        treatmentRepository.save(treatment);
    }

    @Transactional
    public void completeTreatment(Long actorId, Long treatmentId, TreatmentCompleteRequest request) {
        MedicalActGuard.requireClinician();
        TreatmentEntity treatment = getTreatmentForUpdate(treatmentId);

        if (treatment.getTreatmentStatus() == TreatmentStatus.COMPLETED) {
            throw new BusinessException("이미 완료된 진료입니다.");
        }

        if (treatment.getTreatmentStatus() == TreatmentStatus.CANCELLED) {
            throw new BusinessException("취소된 진료는 완료할 수 없습니다.");
        }

        if (treatment.getTreatmentStatus() != TreatmentStatus.IN_PROGRESS) {
            throw new BusinessException("진료를 시작한 뒤에만 완료할 수 있습니다.");
        }

        if (treatment.getTreatmentDoc() == null || treatment.getTreatmentDoc().getRole() != RoleType.DOCTOR) {
            throw new BusinessException("담당 의사가 없는 진료는 완료할 수 없습니다.");
        }
        requireAssigned(treatment, actorId);
        requireLatest(treatment, request.getRevisionNo());

        treatment.complete(request.getComment());
        treatmentRepository.save(treatment);

        if (autoCompleteReservationOnTreatmentComplete && treatment.getCheckInEntity() != null) {
            reservationService.completeReservationByCheckInId(treatment.getCheckInEntity().getCheckInId());
        }

        eventPublisher.publish(new TreatmentCompletedEvent(
                treatment.getTreatmentId(),
                resolvePatientNo(treatment),
                treatment.getTreatmentType().name(),
                TenantContext.getTenantId()
        ));

        runAfterCommit(treatmentNotificationService.prepareTreatmentCompletedNotification(treatment));
    }

    @Transactional
    public void cancelTreatment(Long actorId, Long treatmentId, String cancelReason) {
        String reason = CancelReason.require(cancelReason);
        TreatmentEntity treatment = getTreatmentForUpdate(treatmentId);

        if (treatment.getTreatmentStatus() == TreatmentStatus.CANCELLED) {
            throw new BusinessException("이미 취소된 진료입니다.");
        }
        if (treatment.getTreatmentStatus() == TreatmentStatus.COMPLETED) {
            throw new BusinessException("완료된 진료는 취소할 수 없습니다.");
        }
        TreatmentPaymentGuard paymentGuard = treatmentPaymentGuard.getIfAvailable();
        if (paymentGuard != null && paymentGuard.hasCollectedPayment(treatmentId)) {
            throw new BusinessException("수납이 완료된 진료는 환불 후에만 취소할 수 있습니다.");
        }
        treatment.cancel(reason);
        treatmentRepository.save(treatment);
        auditService.logAuditRequired(actorId, "UPDATE", "Treatment", String.valueOf(treatmentId),
                "진행", "취소 사유 " + reason, null, null);
        cancelListeners.forEach(listener -> listener.treatmentCancelled(actorId, treatmentId, reason));

        eventPublisher.publish(new TreatmentCancelledEvent(
                treatment.getTreatmentId(),
                resolvePatientNo(treatment),
                cancelReason
        ));
    }


    @Transactional
    public TreatmentEntity createTreatmentFromCheckIn(CheckInEntity requested) {

        CheckInEntity checkIn = checkInService.lockCheckInForTreatment(requested.getCheckInId());
        if (checkIn.getCheckInStatus() != CheckInStatus.COMPLETED) {
            throw new BusinessException("완료된 접수만 진료를 생성할 수 있습니다.");
        }

        List<TreatmentEntity> existingTreatments = treatmentRepository.findByCheckInEntity_CheckInId(
                checkIn.getCheckInId());
        if (!existingTreatments.isEmpty()) {
            throw new DuplicateException("이미 해당 접수로 생성된 진료가 있습니다.");
        }

        DepartmentEntity department = checkIn.getDepartmentEntity();
        if (department == null) {
            throw new BusinessException("접수 진료과가 없습니다.");
        }

        UserEntity defaultDoctor = resolveDoctor(checkIn.getUserEntity() != null ? checkIn.getUserEntity().getId() : null);
        requireDoctorPresent(defaultDoctor, LocalDateTime.now());

        TreatmentEntity treatment = TreatmentEntity.builder()
                .checkInEntity(checkIn)
                .patientEntity(checkIn.getPatientEntity())
                .treatmentType(TreatmentType.OUTPATIENT)
                .treatmentDate(LocalDateTime.now())
                .treatmentStatus(TreatmentStatus.PENDING)
                .departmentEntity(department)
                .treatmentDept(department.getName())
                .treatmentDoc(defaultDoctor)
                .build();

        TreatmentEntity saved;
        try {
            saved = treatmentRepository.saveAndFlush(treatment);
        } catch (DataIntegrityViolationException exception) {
            throw new DuplicateException("이미 해당 접수로 생성된 진료가 있습니다.", exception);
        }

        createTreatmentTypeEntity(saved, TreatmentType.OUTPATIENT, checkIn);

        eventPublisher.publish(new TreatmentCreatedEvent(
                saved.getTreatmentId(),
                checkIn.getPatientEntity().getPatientNoValue(),
                checkIn.getPatientEntity().getPatientName(),
                saved.getTreatmentType().name(),
                saved.getTreatmentDate()
        ));

        return saved;
    }

    public Long findStoredPatientNo(Long treatmentId) {
        return treatmentRepository.findStoredPatientNo(treatmentId);
    }

    private Long resolvePatientNo(TreatmentEntity treatment) {
        if (treatment.getTreatmentId() != null) {
            return treatmentRepository.findStoredPatientNo(treatment.getTreatmentId());
        }
        return null;
    }

    private static boolean isAssigned(TreatmentEntity treatment, Long userId) {
        return treatment.getTreatmentDoc() != null && Objects.equals(treatment.getTreatmentDoc().getId(), userId);
    }

    private static void requireAssigned(TreatmentEntity treatment, Long actorId) {
        if (!isAssigned(treatment, actorId)) {
            throw new ForbiddenException("진료 소견은 이 진료의 담당의만 쓸 수 있습니다. 담당의가 바뀌었다면 먼저 인계를 받아 주세요.");
        }
    }

    private static void requireLatest(TreatmentEntity treatment, Integer revisionNo) {
        if (revisionNo == null) {
            throw new BusinessException("진료를 다시 연 뒤 저장해 주세요. 어느 내용을 보고 고쳤는지 알 수 없습니다.");
        }
        if (treatment.getRevisionNo() != revisionNo) {
            throw new DuplicateException("그사이 진료 내용이 바뀌었습니다. 바뀐 내용을 확인한 뒤 다시 저장해 주세요.");
        }
    }

    private UserEntity successor(Long actorId, TreatmentEntity treatment, TreatmentUpdateRequest request) {
        String reason = request.getHandoverReason();
        if (reason == null || reason.isBlank() || reason.strip().length() > 200) {
            throw new BusinessException("담당의를 바꾸려면 인계 사유를 1자에서 200자로 적어 주세요.");
        }
        Long current = treatment.getTreatmentDoc().getId();
        UserEntity doctor = resolveDoctor(request.getDoctorId());
        boolean onLeave = doctorLeaves.lockAndFind(Set.of(current, doctor.getId()), List.of(LocalDateTime.now())).contains(current);
        if (!current.equals(actorId)) {
            if (!doctor.getId().equals(actorId)) {
                throw new ForbiddenException("담당의가 아니면 본인에게만 인계받을 수 있습니다.");
            }
            if (!onLeave && userService.lockActiveMember(current)) {
                throw new ForbiddenException("담당의가 근무할 수 있는 동안에는 담당의만 인계할 수 있습니다.");
            }
        }
        requireDoctorPresent(doctor, treatment.getTreatmentStartTime() != null
                ? treatment.getTreatmentStartTime() : LocalDateTime.now());
        auditService.logAuditRequired(actorId, "HANDOVER", "Treatment", String.valueOf(treatment.getTreatmentId()),
                Map.of("doctorId", current), Map.of("doctorId", doctor.getId(), "reason", reason.strip()), null, null);
        return doctor;
    }

    private void requireDoctorPresent(UserEntity doctor, LocalDateTime treatedAt) {
        if (doctorLeaves.lockAndCheck(doctor.getId(), List.of(treatedAt))) {
            throw new BusinessException("진료 시각에 휴진인 의사는 담당의로 지정할 수 없습니다. 다른 의사를 골라 주세요.");
        }
        userService.requireActiveMember(doctor.getId());
    }

    private UserEntity resolveDoctor(Long userId) {
        if (userId == null) {
            throw new BusinessException("담당 의사를 지정해 주세요.");
        }
        UserEntity user = userService.getUserInInstitution(userId);
        if (user.getRole() != RoleType.DOCTOR) {
            throw new BusinessException("담당 의사는 의사 역할의 직원이어야 합니다.");
        }
        if (user.getAccountStatus() != com.sleekydz86.domain.user.type.AccountStatus.ACTIVE) {
            throw new BusinessException("사용할 수 없는 계정은 담당 의사로 지정할 수 없습니다.");
        }
        return user;
    }
}