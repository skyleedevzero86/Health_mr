package com.sleekydz86.domain.patient.service;

import com.sleekydz86.core.security.encryption.UnreadableValue;
import com.sleekydz86.domain.common.page.StablePage;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.audit.service.ChangedFields;
import com.sleekydz86.core.clinical.PatientRecordGuard;
import com.sleekydz86.core.common.exception.ConstraintViolationDiagnostics;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.service.BaseService;
import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.domain.patient.dto.PatientDuplicateResponse;
import com.sleekydz86.domain.patient.dto.PatientRegisterRequest;
import com.sleekydz86.domain.patient.dto.PatientSearchRequest;
import com.sleekydz86.domain.patient.dto.PatientUpdateRequest;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.patient.service.generators.PatientNumberGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.HashMap;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PatientService implements BaseService<PatientEntity, Long> {

    private static final String LINKED_RECORDS = "연결된 기록이 있는 환자는 지울 수 없습니다.";

    private final PatientRepository patientRepository;
    private final PatientNumberGenerator patientNumberGenerator;
    private final EventPublisher eventPublisher;
    private final BlindIndexService blindIndexService;
    private final AuditService auditService;
    private final ObjectProvider<PatientRecordGuard> recordGuards;

    public PatientEntity getPatientByNo(Long patientNo) {
        return patientRepository.findByPatientNo(patientNo)
                .orElseThrow(() -> new NotFoundException("환자를 찾을 수 없습니다. PatientNo: " + patientNo));
    }

    @Transactional
    public void lockPatientInInstitution(Long patientNo) {
        patientRepository.findForDeletion(patientNo, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("환자를 찾을 수 없습니다. PatientNo: " + patientNo));
    }

    public PatientEntity getPatientInInstitution(Long patientNo) {
        return getPatientInCurrentInstitution(patientNo);
    }

    private PatientEntity getPatientInCurrentInstitution(Long patientNo) {
        String institution = TenantContext.requireTenantId();
        return patientRepository.findByPatientNoAndInttCd(patientNo, institution)
                .orElseThrow(() -> new NotFoundException("환자를 찾을 수 없습니다. PatientNo: " + patientNo));
    }

    @Transactional
    public PatientEntity readPatientWithAudit(Long userId, Long patientNo, String reason) {
        PatientEntity patient = getPatientInCurrentInstitution(patientNo);
        auditService.logRead(userId, "Patient", String.valueOf(patientNo), reason);
        return patient;
    }

    @Transactional
    public List<PatientEntity> readPatientsByName(Long userId, String name, String reason) {
        List<PatientEntity> patients = searchPatientsByName(name);
        auditService.logRead(userId, "Patient", "search:name", reason);
        return patients;
    }

    @Transactional
    public List<PatientEntity> readPatientsByCriteria(Long userId, PatientSearchRequest request, String reason) {
        List<PatientEntity> patients = searchPatients(request);
        auditService.logRead(userId, "Patient", "search:advanced", reason);
        return patients;
    }

    @Transactional
    public Page<PatientEntity> readAllPatients(Long userId, Pageable pageable, String reason) {
        Page<PatientEntity> patients = getAllPatients(pageable);
        auditService.logRead(userId, "Patient", "all", reason);
        return patients;
    }

    @Transactional
    public List<PatientEntity> readRecentPatients(Long userId, int days, String reason) {
        List<PatientEntity> patients = getRecentPatients(days);
        auditService.logRead(userId, "Patient", "recent:" + days, reason);
        return patients;
    }

    @Transactional
    public List<PatientDuplicateResponse> readDuplicateCandidates(Long userId, Long patientNo, String reason) {
        String institution = TenantContext.requireTenantId();
        PatientEntity patient = getPatientInCurrentInstitution(patientNo);
        Map<Long, PatientEntity> candidates = new LinkedHashMap<>();
        patientRepository.findByPatientNameAndInttCd(patient.getPatientName(), institution)
                .forEach(found -> candidates.put(found.getPatientNoValue(), found));
        if (patient.getTelHmac() != null) {
            patientRepository.findByTelHmacAndInttCd(patient.getTelHmac(), institution)
                    .forEach(found -> candidates.put(found.getPatientNoValue(), found));
        }
        candidates.remove(patientNo);
        auditService.logRead(userId, "Patient", "duplicates:" + patientNo, reason);
        return candidates.values().stream()
                .map(found -> new PatientDuplicateResponse(found.getPatientNoValue(), found.getPatientName(),
                        Objects.equals(patient.getPatientName(), found.getPatientName()),
                        patient.getPatientBirth() != null && patient.getPatientBirth().equals(found.getPatientBirth()),
                        patient.getTelHmac() != null && patient.getTelHmac().equals(found.getTelHmac())))
                .toList();
    }

    public List<PatientEntity> searchPatientsByName(String name) {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("환자 이름은 필수입니다.");
        }
        return patientRepository.findByPatientNameAndInttCd(name, TenantContext.requireTenantId());
    }

    public List<PatientEntity> searchPatients(PatientSearchRequest request) {
        String institution = TenantContext.requireTenantId();
        return patientRepository.searchPatientsInInstitution(
                request.getName(),
                blindIndexService.hmacPhone(request.getTel()),
                blindIndexService.hmacEmail(request.getEmail()),
                institution
        );
    }

    public Page<PatientEntity> getAllPatients(Pageable pageable) {
        return patientRepository.findByInttCd(TenantContext.requireTenantId(), StablePage.of(pageable, PatientEntity.class, "patientNo.value"));
    }

    public List<PatientEntity> getRecentPatients(int days) {
        String institution = TenantContext.requireTenantId();
        LocalDate since = LocalDate.now().minusDays(days);
        return patientRepository.findRecentPatientsByInttCd(since, institution);
    }

    public String findPatientRrnByPatientNo(Long patientNo) {
        String rrn = patientRepository.findByPatientNo(patientNo)
                .map(PatientEntity::getPatientRrnValue)
                .orElseThrow(() -> new NotFoundException("해당 환자의 주민번호를 찾을 수 없습니다. patientNo: " + patientNo));
        if (UnreadableValue.is(rrn)) {
            throw new BusinessException("주민등록번호를 해독할 수 없어 진행하지 않습니다. 신분증을 확인해 복구한 뒤 다시 시도해 주세요.");
        }
        return rrn;
    }

    @Transactional
    public PatientEntity registerPatient(Long actorId, PatientRegisterRequest request) {
        PatientEntity patient = registerPatient(request);
        recordChange(actorId, "CREATE", patient.getPatientNoValue(), null);
        return patient;
    }

    @Transactional
    public PatientEntity registerPatient(PatientRegisterRequest request) {
        String institution = TenantContext.requireTenantId();
        Long patientNoValue = patientNumberGenerator.generate();

        validateNotDuplicate(patientRepository.existsByRrnHmac(blindIndexService.hmacRrn(request.getPatientRrn())),
                "이미 등록된 주민등록번호입니다.");
        if ("Y".equals(request.getPatientForeign())
                && request.getPatientPassport() != null
                && !request.getPatientPassport().isBlank()) {
            validateNotDuplicate(
                    patientRepository.existsByPassportHmac(blindIndexService.hmacPassport(request.getPatientPassport())),
                    "이미 등록된 여권번호입니다.");
        }

        PatientNumber patientNo = PatientNumber.of(patientNoValue);

        PatientEntity patient = request.toEntity(patientNo);
        patient.setInttCd(institution);
        patient.updateLastVisit();

        PatientEntity savedPatient = persistNewPatient(patient);

        eventPublisher.publish(new com.sleekydz86.core.event.domain.PatientRegisteredEvent(
                savedPatient.getPatientNoValue()
        ));

        return savedPatient;
    }

    private PatientEntity persistNewPatient(PatientEntity patient) {
        try {
            return patientRepository.persistNew(patient);
        } catch (DataIntegrityViolationException e) {
            String violated = violatedConstraint(e);
            if (violated.endsWith(PatientEntity.RRN_HMAC_UNIQUE)) {
                throw new DuplicateException("이미 등록된 주민등록번호입니다.");
            }
            if (violated.equals("primary") || violated.endsWith(".primary")) {
                log.error("환자 번호 {} 가 이미 있어 등록을 멈춥니다. 번호 카운터 점검이 필요합니다. {}", patient.getPatientNoValue(),
                    ConstraintViolationDiagnostics.from(e).describe());
                throw new IllegalStateException("환자 번호 카운터가 실제 번호와 맞지 않아 등록을 멈춥니다.");
            }
            log.error("환자 등록 중 알 수 없는 제약 위반으로 등록을 멈춥니다. 환자 번호 {} {}", patient.getPatientNoValue(),
                    ConstraintViolationDiagnostics.from(e).describe());
            throw new IllegalStateException("환자 등록 중 데이터 제약 위반이 발생해 등록을 멈춥니다.");
        }
    }

    private String violatedConstraint(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation && violation.getConstraintName() != null) {
                return violation.getConstraintName().toLowerCase(Locale.ROOT);
            }
        }
        return "";
    }

    @Transactional
    public PatientEntity updatePatient(Long actorId, Long patientNo, PatientUpdateRequest request) {
        Map<String, Object> before = fields(getPatientInCurrentInstitution(patientNo));
        PatientEntity updated = updatePatient(patientNo, request);
        recordChange(actorId, "UPDATE", patientNo, ChangedFields.between(before, fields(updated)));
        return updated;
    }

    @Transactional
    public PatientEntity updatePatient(Long patientNo, PatientUpdateRequest request) {
        PatientEntity patient = getPatientInCurrentInstitution(patientNo);

        patient.updateInfo(
                request.getPatientName(),
                request.getPatientAddress(),
                request.getEmailValueObject(),
                request.getTelValueObject()
        );

        if (request.getPatientEmail() != null) {
            patient.changeEmail(request.getEmailValueObject());
        }

        if (request.getPatientTel() != null) {
            patient.changePhoneNumber(request.getTelValueObject());
        }

        if (request.getPatientHypassYN() != null) {
            patient.setHypass("Y".equals(request.getPatientHypassYN()));
        }

        if (request.getGuardian() != null) {
            patient.setGuardian(request.getGuardian());
        }

        PatientEntity updatedPatient = patientRepository.save(patient);

        eventPublisher.publish(new com.sleekydz86.core.event.domain.PatientUpdatedEvent(
                updatedPatient.getPatientNoValue(),
                updatedPatient.getPatientName()
        ));

        return updatedPatient;
    }

    @Transactional
    public void changeName(Long actorId, Long patientNo, String confirmedName, String newName) {
        PatientEntity patient = patientRepository.findForDeletion(patientNo, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("환자를 찾을 수 없습니다. PatientNo: " + patientNo));
        if (!patient.getPatientName().equals(confirmedName)) {
            throw new DuplicateException("그사이 환자 이름이 바뀌었습니다. 바뀐 이름을 확인한 뒤 다시 반영해 주세요.");
        }
        Map<String, Object> before = fields(patient);
        patient.updateInfo(newName, null, null, null);
        patientRepository.saveAndFlush(patient);
        recordChange(actorId, "UPDATE", patientNo, ChangedFields.between(before, fields(patient)));
        eventPublisher.publish(new com.sleekydz86.core.event.domain.PatientUpdatedEvent(patient.getPatientNoValue(), patient.getPatientName()));
    }

    @Transactional
    public void deletePatient(Long actorId, Long patientNo) {
        deletePatient(patientNo);
        recordChange(actorId, "DELETE", patientNo, null);
    }

    private void recordChange(Long actorId, String action, Long patientNo, Object detail) {
        auditService.logAuditRequired(actorId, action, "Patient", String.valueOf(patientNo), null, detail, null, null);
    }

    private static Map<String, Object> fields(PatientEntity patient) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("이름", patient.getPatientName());
        fields.put("주소", patient.getPatientAddress());
        fields.put("이메일", patient.getPatientEmailValue());
        fields.put("연락처", patient.getPatientTelValue());
        fields.put("하이패스", patient.getPatientHypassYNValue());
        fields.put("보호자", patient.getGuardian());
        return fields;
    }

    @Transactional
    public void deletePatient(Long patientNo) {
        PatientEntity patient = patientRepository.findForDeletion(patientNo, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("환자를 찾을 수 없습니다. PatientNo: " + patientNo));
        if (recordGuards.stream().anyMatch(guard -> guard.hasRecords(patientNo))) {
            throw new BusinessException(LINKED_RECORDS);
        }
        try {
            patientRepository.delete(patient);
            patientRepository.flush();
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(LINKED_RECORDS, e);
        }
    }
}

