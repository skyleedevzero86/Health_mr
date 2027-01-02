package com.sleekydz86.emrclinical.prescription.service;

import com.sleekydz86.core.common.time.DayEnd;
import com.sleekydz86.domain.common.tenant.MedicalActGuard;
import com.sleekydz86.domain.common.tenant.TenantGuard;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.domain.common.page.RowChunks;
import com.sleekydz86.domain.common.page.StablePage;
import com.sleekydz86.domain.common.service.BaseService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.emrclinical.prescription.api.dto.AdministrativeActionItemResponse;
import com.sleekydz86.emrclinical.prescription.api.dto.AdministrativeActionResponse;
import com.sleekydz86.emrclinical.prescription.api.dto.DrugInfoItemResponse;
import com.sleekydz86.emrclinical.prescription.dto.AdministrativeActionCheckResult;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionCreateRequest;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionExportRow;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionItemCreateRequest;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionUpdateRequest;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionItemEntity;
import com.sleekydz86.emrclinical.prescription.repository.PrescriptionRepository;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.service.ClinicalCancelListener;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.PrescriptionStatus;
import com.sleekydz86.emrclinical.types.PrescriptionType;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import com.sleekydz86.core.audit.service.AuditService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PrescriptionService implements BaseService<PrescriptionEntity, Long> {

    private final PrescriptionRepository prescriptionRepository;
    private final TreatmentService treatmentService;
    private final PatientService patientService;
    private final UserService userService;
    private final DrugInfoService drugInfoService;
    private final DrugAdministrativeActionService adminActionService;
    private final AuditService auditService;
    private final PlatformTransactionManager transactionManager;
    
    @Autowired(required = false)
    private List<ClinicalCancelListener> cancelListeners = List.of();

    @Value("${drug-info.api.validation.enabled:true}")
    private boolean drugValidationEnabled;
    
    @Value("${drug-administrative-action.validation.check-on-prescription:true}")
    private boolean checkAdministrativeActionOnPrescription;

    @Transactional
    public PrescriptionEntity readPrescriptionById(Long userId, Long prescriptionId, String reason) {
        PrescriptionEntity prescription = getPrescriptionById(prescriptionId);
        auditService.logRead(userId, "Prescription", String.valueOf(prescriptionId), reason);
        return prescription;
    }

    @Transactional
    public PrescriptionEntity readPrescriptionByTreatmentId(Long userId, Long treatmentId, String reason) {
        PrescriptionEntity prescription = getPrescriptionByTreatmentId(treatmentId);
        auditService.logRead(userId, "Prescription", String.valueOf(prescription.getPrescriptionId()), reason);
        return prescription;
    }

    @Transactional
    public List<PrescriptionEntity> readPrescriptionsByTreatmentId(Long userId, Long treatmentId, String reason) {
        List<PrescriptionEntity> prescriptions = withDetails(
                prescriptionRepository.findListByTreatmentIdAndInttCd(treatmentId, TenantContext.requireTenantId()));
        if (prescriptions.isEmpty()) {
            throw new NotFoundException("해당 진료에 대한 처방을 찾을 수 없습니다. TreatmentId: " + treatmentId);
        }
        auditService.logRead(userId, "Prescription", "treatment:" + treatmentId, reason);
        return prescriptions;
    }

    @Transactional
    public Page<PrescriptionEntity> readPrescriptionsByPatientNo(Long userId, Long patientNo, Pageable pageable, String reason) {
        Page<PrescriptionEntity> prescriptions = getPrescriptionsByPatientNo(patientNo, pageable);
        auditService.logRead(userId, "Prescription", "patient:" + patientNo, reason);
        return prescriptions;
    }

    @Transactional
    public Page<PrescriptionEntity> readPrescriptionsByDoctor(Long userId, Long doctorId, Pageable pageable, String reason) {
        Page<PrescriptionEntity> prescriptions = getPrescriptionsByDoctor(doctorId, pageable);
        auditService.logRead(userId, "Prescription", "doctor:" + doctorId, reason);
        return prescriptions;
    }

    @Transactional
    public Page<PrescriptionEntity> readPrescriptionsByStatus(Long userId, PrescriptionStatus status, Pageable pageable, String reason) {
        Page<PrescriptionEntity> prescriptions = getPrescriptionsByStatus(status, pageable);
        auditService.logRead(userId, "Prescription", "status:" + status, reason);
        return prescriptions;
    }

    @Transactional
    public Page<PrescriptionEntity> readPrescriptionsByType(Long userId, PrescriptionType type, Pageable pageable, String reason) {
        Page<PrescriptionEntity> prescriptions = getPrescriptionsByType(type, pageable);
        auditService.logRead(userId, "Prescription", "type:" + type, reason);
        return prescriptions;
    }

    @Transactional
    public Page<PrescriptionEntity> readAllPrescriptions(Long userId, Pageable pageable, String reason) {
        Page<PrescriptionEntity> prescriptions = getAllPrescriptions(pageable);
        auditService.logRead(userId, "Prescription", "all", reason);
        return prescriptions;
    }

    @Transactional
    public List<PrescriptionEntity> readPrescriptionsByDateRange(Long userId, LocalDate start, LocalDate end, String reason) {
        List<PrescriptionEntity> prescriptions = getPrescriptionsByDateRange(start, end);
        auditService.logRead(userId, "Prescription", "date-range:" + start + "~" + end, reason);
        return prescriptions;
    }

    @Transactional
    public List<PrescriptionEntity> readTodayPrescriptions(Long userId, String reason) {
        List<PrescriptionEntity> prescriptions = getTodayPrescriptions();
        auditService.logRead(userId, "Prescription", "today", reason);
        return prescriptions;
    }

    @Transactional
    public void exportPrescriptions(Long userId, Long patientNo, Long doctorId, LocalDate startDate, LocalDate endDate,
                                    String reason, Consumer<PrescriptionExportRow> sink) {
        String target;
        if (patientNo != null) {
            patientService.getPatientInInstitution(patientNo);
            exportRows(patientNo, null, sink);
            target = "export:patient:" + patientNo;
        } else if (doctorId != null) {
            userService.getUserInInstitution(doctorId);
            exportRows(null, doctorId, sink);
            target = "export:doctor:" + doctorId;
        } else if (startDate != null && endDate != null) {
            String institution = TenantContext.requireTenantId();
            LocalDateTime end = DayEnd.of(endDate);
            RowChunks.forEach(last -> prescriptionRepository.findExportRowsByPeriod(institution,
                    last == null ? startDate.atStartOfDay() : last.prescriptionDate(), end,
                    last == null ? 0L : last.prescriptionId(), Limit.of(RowChunks.SIZE)), sink);
            target = "export:date-range:" + startDate + "~" + endDate;
        } else {
            exportRows(null, null, sink);
            target = "export:all";
        }
        auditService.logRead(userId, "Prescription", target, reason);
    }

    private void exportRows(Long patientNo, Long doctorId, Consumer<PrescriptionExportRow> sink) {
        String institution = TenantContext.requireTenantId();
        RowChunks.forEach(last -> prescriptionRepository.findExportRows(institution, patientNo, doctorId,
                last == null ? 0L : last.prescriptionId(), Limit.of(RowChunks.SIZE)), sink);
    }

    private Page<PrescriptionEntity> withDetails(Page<PrescriptionEntity> page) {
        withDetails(page.getContent());
        return page;
    }

    private List<PrescriptionEntity> withDetails(List<PrescriptionEntity> prescriptions) {
        RowChunks.split(prescriptions.stream().map(PrescriptionEntity::getPrescriptionId).toList(), ids -> {
            prescriptionRepository.loadPeople(ids);
            prescriptionRepository.loadItems(ids);
        });
        return prescriptions;
    }

    private static Pageable stable(Pageable pageable) {
        return StablePage.of(pageable, PrescriptionEntity.class, "prescriptionId");
    }

    public PrescriptionEntity getPrescriptionById(Long prescriptionId) {
        return TenantGuard.requireOwned(
                validateExists(prescriptionRepository, prescriptionId, "처방을 찾을 수 없습니다. ID: " + prescriptionId),
                "처방을 찾을 수 없습니다. ID: " + prescriptionId);
    }

    public PrescriptionEntity getPrescriptionByTreatmentId(Long treatmentId) {
        return prescriptionRepository.findByTreatmentIdAndInttCd(treatmentId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("해당 진료에 대한 처방을 찾을 수 없습니다. TreatmentId: " + treatmentId));
    }

    public Page<PrescriptionEntity> getPrescriptionsByPatientNo(Long patientNo, Pageable pageable) {
        patientService.getPatientInInstitution(patientNo);
        return withDetails(prescriptionRepository.findByPatientNoAndInttCd(patientNo, TenantContext.requireTenantId(), stable(pageable)));
    }

    public Page<PrescriptionEntity> getPrescriptionsByDoctor(Long doctorId, Pageable pageable) {
        userService.getUserInInstitution(doctorId);
        return withDetails(prescriptionRepository.findByDoctorIdAndInttCd(doctorId, TenantContext.requireTenantId(), stable(pageable)));
    }

    public Page<PrescriptionEntity> getPrescriptionsByStatus(PrescriptionStatus status, Pageable pageable) {
        return withDetails(prescriptionRepository.findByPrescriptionStatusAndInttCd(status, TenantContext.requireTenantId(), stable(pageable)));
    }

    public Page<PrescriptionEntity> getPrescriptionsByType(PrescriptionType type, Pageable pageable) {
        return withDetails(prescriptionRepository.findByPrescriptionTypeAndInttCd(type, TenantContext.requireTenantId(), stable(pageable)));
    }

    public Page<PrescriptionEntity> getAllPrescriptions(Pageable pageable) {
        return withDetails(prescriptionRepository.findByInttCd(TenantContext.requireTenantId(), stable(pageable)));
    }

    public List<PrescriptionEntity> getPrescriptionsByDateRange(LocalDate start, LocalDate end) {
        LocalDateTime startDateTime = start.atStartOfDay();
        LocalDateTime endDateTime = DayEnd.of(end);
        return withDetails(prescriptionRepository.findByPeriodAndInttCd(startDateTime, endDateTime, TenantContext.requireTenantId()));
    }

    public List<PrescriptionEntity> getTodayPrescriptions() {
        return withDetails(prescriptionRepository.findByPeriodAndInttCd(LocalDate.now().atStartOfDay(), DayEnd.of(LocalDate.now()), TenantContext.requireTenantId()));
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public PrescriptionEntity registerPrescription(PrescriptionCreateRequest request) {
        return registerWithChecks(request).prescription();
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public Registered registerWithChecks(PrescriptionCreateRequest request) {
        MedicalActGuard.requireClinician();
        validateTreatmentAndPatient(request);
        List<ItemLookup> lookups = lookUpItems(request);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        return new Registered(transaction.execute(status -> savePrescription(request, lookups)), administrativeActions(request, lookups));
    }

    public record Registered(PrescriptionEntity prescription, AdministrativeActionCheckResult administrativeAction) {
    }

    private AdministrativeActionCheckResult administrativeActions(PrescriptionCreateRequest request, List<ItemLookup> lookups) {
        if (!checkAdministrativeActionOnPrescription || lookups.isEmpty()) {
            return AdministrativeActionCheckResult.skipped();
        }
        List<String> unverified = new ArrayList<>();
        for (int i = 0; i < lookups.size(); i++) {
            String code = request.getPrescriptionItems().get(i).getDrugCode();
            if (lookups.get(i).actionUnknown() && !unverified.contains(code)) {
                unverified.add(code);
            }
        }
        return AdministrativeActionCheckResult.of(
                lookups.stream().map(ItemLookup::warning).filter(Objects::nonNull).distinct().toList(), unverified);
    }

    private void validateTreatmentAndPatient(PrescriptionCreateRequest request) {
        TreatmentEntity treatment = treatmentService.getTreatmentById(request.getTreatmentId());
        Long treatmentPatientNo = treatmentService.findStoredPatientNo(treatment.getTreatmentId());
        if (treatmentPatientNo == null) {
            throw new BusinessException("진료에 환자 정보가 없습니다.");
        }
        PatientEntity patient = patientService.getPatientInInstitution(request.getPatientNo());
        if (!treatmentPatientNo.equals(patient.getPatientNoValue())) {
            throw new BusinessException("처방 환자는 진료 환자와 같아야 합니다.");
        }
    }

    private List<ItemLookup> lookUpItems(PrescriptionCreateRequest request) {
        List<ItemLookup> lookups = new ArrayList<>();
        if (request.getPrescriptionItems() == null) {
            return lookups;
        }
        for (PrescriptionItemCreateRequest itemRequest : request.getPrescriptionItems()) {
            String specialNote = lookUpDrugNote(itemRequest);
            lookups.add(lookUpAdministrativeWarning(itemRequest.getDrugCode(), specialNote));
        }
        return lookups;
    }

    private ItemLookup lookUpAdministrativeWarning(String drugCode, String specialNote) {
        if (!checkAdministrativeActionOnPrescription || drugCode == null) {
            return new ItemLookup(specialNote, null, false);
        }
        try {
            AdministrativeActionResponse actions = adminActionService.findAdministrativeAction(drugCode);
            List<AdministrativeActionItemResponse> active = adminActionService.activeActions(actions);
            String warning = active.isEmpty() ? null : adminActionService.buildWarningMessage(active.get(0));
            return new ItemLookup(specialNote, warning, adminActionService.hasUnreadAction(actions));
        } catch (RuntimeException e) {
            log.warn("행정처분을 확인하지 못했습니다. 처방은 등록하고 확인하지 못한 약으로 알립니다. drugCode={} reason={}",
                    drugCode, e.getClass().getSimpleName());
            return new ItemLookup(specialNote, null, true);
        }
    }

    private record ItemLookup(String specialNote, String warning, boolean actionUnknown) {
    }

    private PrescriptionEntity savePrescription(PrescriptionCreateRequest request, List<ItemLookup> lookups) {
        requireNotCancelled(request.getTreatmentId(), "등록");
        TreatmentEntity treatment = treatmentService.getTreatmentById(request.getTreatmentId());
        Long treatmentPatientNo = treatmentService.findStoredPatientNo(treatment.getTreatmentId());
        if (treatmentPatientNo == null) {
            throw new BusinessException("진료에 환자 정보가 없습니다.");
        }
        PatientEntity patient = patientService.getPatientInInstitution(request.getPatientNo());
        if (!treatmentPatientNo.equals(patient.getPatientNoValue())) {
            throw new BusinessException("처방 환자는 진료 환자와 같아야 합니다.");
        }
        UserEntity doctor = resolveDoctor(request.getPrescriptionDocId());

        PrescriptionEntity prescription = PrescriptionEntity.builder()
                .treatmentEntity(treatment)
                .patientEntity(patient)
                .prescriptionDoc(doctor)
                .prescriptionType(request.getPrescriptionType())
                .prescriptionDate(LocalDateTime.now())
                .prescriptionStatus(PrescriptionStatus.PENDING)
                .prescriptionMemo(request.getPrescriptionMemo())
                .build();

        if (request.getPrescriptionItems() != null && !request.getPrescriptionItems().isEmpty()) {
            List<String> warnings = new ArrayList<>();
            List<PrescriptionItemEntity> items = new ArrayList<>();
            List<PrescriptionItemCreateRequest> itemRequests = request.getPrescriptionItems();
            for (int i = 0; i < itemRequests.size(); i++) {
                ItemLookup lookup = lookups.get(i);
                PrescriptionItemEntity item = buildPrescriptionItem(itemRequests.get(i), lookup.specialNote(), prescription);
                String warning = lookup.warning();
                if (warning != null) {
                    warnings.add(warning);
                    String currentNote = item.getSpecialNote();
                    if (currentNote == null || currentNote.isBlank()) {
                        item.setSpecialNote(warning);
                    } else {
                        item.setSpecialNote(currentNote + "\n\n" + warning);
                    }
                }
                items.add(item);
            }
            items.forEach(prescription::addItem);
            
            if (!warnings.isEmpty()) {
                log.warn("처방전에 행정처분 이력이 있는 약물 포함: prescriptionId={}, warnings={}", 
                        prescription.getPrescriptionId(), warnings.size());
            }
        }

        return prescriptionRepository.save(prescription);
    }

    private PrescriptionItemEntity createPrescriptionItem(PrescriptionItemCreateRequest request, PrescriptionEntity prescription) {
        PrescriptionItemEntity item = PrescriptionItemEntity.builder()
                .prescriptionEntity(prescription)
                .drugCode(request.getDrugCode())
                .drugName(request.getDrugName())
                .dosage(request.getDosage())
                .dose(request.getDose())
                .frequency(request.getFrequency())
                .days(request.getDays())
                .totalQuantity(request.getTotalQuantity())
                .unit(request.getUnit())
                .specialNote(request.getSpecialNote())
                .build();
        item.calculateTotalQuantity();
        return item;
    }
    
    private PrescriptionItemEntity buildPrescriptionItem(
            PrescriptionItemCreateRequest request, String specialNote, PrescriptionEntity prescription) {
        PrescriptionItemEntity item = PrescriptionItemEntity.builder()
                .prescriptionEntity(prescription)
                .drugCode(request.getDrugCode())
                .drugName(request.getDrugName())
                .dosage(request.getDosage())
                .dose(request.getDose())
                .frequency(request.getFrequency())
                .days(request.getDays())
                .totalQuantity(request.getTotalQuantity())
                .unit(request.getUnit())
                .specialNote(specialNote)
                .build();
        item.calculateTotalQuantity();
        return item;
    }

    private String lookUpDrugNote(PrescriptionItemCreateRequest request) {
        String specialNote = request.getSpecialNote();
        
        if (drugValidationEnabled && request.getDrugCode() != null && !request.getDrugCode().isBlank()) {
            try {
                DrugInfoItemResponse drugInfo = drugInfoService.getDrugInfoByItemSeq(request.getDrugCode());
                
                if (drugInfo != null) {
                    if (specialNote == null || specialNote.isBlank()) {
                        specialNote = drugInfoService.buildSpecialNote(drugInfo);
                    } else {
                        String drugInfoNote = drugInfoService.buildSpecialNote(drugInfo);
                        if (drugInfoNote != null && !drugInfoNote.isBlank()) {
                            specialNote = specialNote + "\n\n" + drugInfoNote;
                        }
                    }
                    
                    if ((request.getDosage() == null || request.getDosage().isBlank()) 
                            && drugInfo.getUseMethodQesitm() != null 
                            && !drugInfo.getUseMethodQesitm().isBlank()) {
                        request.setDosage(drugInfo.getUseMethodQesitm());
                    }
                    
                    log.debug("약물 정보 검증 완료: drugCode={}, drugName={}", 
                            request.getDrugCode(), drugInfo.getItemName());
                } else {
                    log.warn("약물 정보를 찾을 수 없습니다: drugCode={}", request.getDrugCode());
                }
            } catch (Exception e) {
                log.error("약물 정보 검증 중 오류 발생: drugCode={}, error={}",
                        request.getDrugCode(), e.getMessage(), e);
            }
        }
        return specialNote;
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public PrescriptionEntity updatePrescription(Long prescriptionId, PrescriptionUpdateRequest request) {
        MedicalActGuard.requireClinician();
        requirePending(prescriptionRepository.findStatusByIdAndInttCd(prescriptionId, TenantContext.requireTenantId())
                .orElseThrow(() -> prescriptionNotFound(prescriptionId)));
        List<String> notes = request.getPrescriptionItems() == null ? List.of()
                : request.getPrescriptionItems().stream().map(item -> Objects.toString(lookUpDrugNote(item), "")).toList();
        return new TransactionTemplate(transactionManager).execute(status -> saveUpdate(prescriptionId, request, notes));
    }

    private PrescriptionEntity saveUpdate(Long prescriptionId, PrescriptionUpdateRequest request, List<String> notes) {
        PrescriptionEntity prescription = getPrescriptionForUpdate(prescriptionId);
        requirePending(prescription.getPrescriptionStatus());

        if (request.getPrescriptionMemo() != null && !request.getPrescriptionMemo().isBlank()) {
            prescription.update(request.getPrescriptionMemo());
        }

        if (!notes.isEmpty()) {
            prescription.getPrescriptionItems().clear();
            for (int i = 0; i < notes.size(); i++) {
                String note = notes.get(i).isEmpty() ? null : notes.get(i);
                prescription.addItem(buildPrescriptionItem(request.getPrescriptionItems().get(i), note, prescription));
            }
        }

        return prescriptionRepository.save(prescription);
    }

    private static void requirePending(PrescriptionStatus status) {
        if (status != PrescriptionStatus.PENDING) {
            throw new BusinessException("대기 상태인 처방만 수정할 수 있습니다.");
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PrescriptionEntity prescribePrescription(Long prescriptionId) {
        MedicalActGuard.requireClinician();
        requireOpenTreatment(prescriptionId, "확정");
        PrescriptionEntity prescription = getPrescriptionForUpdate(prescriptionId);
        try {
            prescription.prescribe();
        } catch (IllegalStateException e) {
            throw new BusinessException(e.getMessage());
        }
        return prescriptionRepository.save(prescription);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void dispensePrescription(Long actorId, Long prescriptionId) {
        MedicalActGuard.requireClinician();
        requireOpenTreatment(prescriptionId, "조제");
        PrescriptionEntity prescription = getPrescriptionForUpdate(prescriptionId);
        String previousStatus = String.valueOf(prescription.getPrescriptionStatus());
        try {
            prescription.dispense();
        } catch (IllegalStateException e) {
            throw new BusinessException(e.getMessage());
        }
        prescriptionRepository.save(prescription);
        auditService.logAuditRequired(actorId, "UPDATE", "Prescription", String.valueOf(prescriptionId),
                "조제 전 상태 " + previousStatus, "조제 완료", null, null);
    }

    @Transactional
    public void cancelPrescription(Long actorId, Long prescriptionId, String cancelReason) {
        MedicalActGuard.requireClinician();
        PrescriptionEntity prescription = getPrescriptionForUpdate(prescriptionId);
        if (prescription.isCancelled()) {
            return;
        }
        try {
            prescription.cancel(cancelReason);
        } catch (IllegalStateException e) {
            throw new BusinessException(e.getMessage());
        }
        prescriptionRepository.save(prescription);
        cancelListeners.forEach(listener -> listener.prescriptionCancelled(actorId, prescriptionId, cancelReason));
    }

    @Transactional
    public void lockWithTreatment(Long prescriptionId) {
        treatmentService.lockStatus(prescriptionRepository.findTreatmentIdByIdAndInttCd(prescriptionId, TenantContext.requireTenantId())
                .orElseThrow(() -> prescriptionNotFound(prescriptionId)));
        getPrescriptionForUpdate(prescriptionId);
    }

    private PrescriptionEntity getPrescriptionForUpdate(Long prescriptionId) {
        return prescriptionRepository.findByIdAndInttCdForUpdate(prescriptionId, TenantContext.requireTenantId())
                .orElseThrow(() -> prescriptionNotFound(prescriptionId));
    }

    private void requireOpenTreatment(Long prescriptionId, String action) {
        Long treatmentId = prescriptionRepository.findTreatmentIdByIdAndInttCd(prescriptionId, TenantContext.requireTenantId())
                .orElseThrow(() -> prescriptionNotFound(prescriptionId));
        requireNotCancelled(treatmentId, action);
    }

    private void requireNotCancelled(Long treatmentId, String action) {
        if (treatmentService.lockStatus(treatmentId) == TreatmentStatus.CANCELLED) {
            throw new BusinessException("취소된 진료의 처방은 " + action + "할 수 없습니다.");
        }
    }

    private static NotFoundException prescriptionNotFound(Long prescriptionId) {
        return new NotFoundException("처방을 찾을 수 없습니다. ID: " + prescriptionId);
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
