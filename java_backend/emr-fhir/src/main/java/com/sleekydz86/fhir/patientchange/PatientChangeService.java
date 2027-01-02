package com.sleekydz86.fhir.patientchange;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.security.encryption.UnreadableValue;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.patient.service.PatientService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class PatientChangeService {

    private static final String AUDIT_ENTITY = "HL7_PATIENT_CHANGE";
    private static final int MAX_SIZE = 100;

    private final Hl7PatientChangeRepository repository;
    private final PatientRepository patientRepository;
    private final PatientService patientService;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public Page<PatientChangeRow> list(PatientChangeStatus status, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw new ValidationException("쪽은 0 이상이고 한 쪽은 1건에서 " + MAX_SIZE + "건까지입니다.");
        }
        return repository.findRows(TenantContext.requireTenantId(), status, PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "changeId")));
    }

    @Transactional
    public PatientChangeDetail read(Long userId, Long changeId) {
        Hl7PatientChangeEntity change = repository.findByChangeIdAndInttCd(changeId, TenantContext.requireTenantId())
                .orElseThrow(PatientChangeService::notFound);
        PatientEntity patient = change.getPatientNo() == null ? null
                : patientRepository.findByPatientNoAndInttCd(change.getPatientNo(), change.getInttCd()).orElse(null);
        if (patient != null) {
            auditService.logRead(userId, "Patient", String.valueOf(change.getPatientNo()), null);
        }
        auditService.logRead(userId, AUDIT_ENTITY, String.valueOf(changeId), null);
        return detail(change, patient);
    }

    @Transactional
    public void apply(Long userId, Long changeId, ApplyPatientChangeRequest request) {
        Hl7PatientChangeEntity change = pending(changeId);
        PatientEntity patient = change.getPatientNo() == null ? null
                : patientRepository.findForDeletion(change.getPatientNo(), change.getInttCd()).orElse(null);
        PatientChangeBlock block = blockOf(change, patient);
        if (block != null) {
            throw new BusinessException(block.getMessage());
        }
        if (PatientComparison.of(change, patient).needsConfirmation() && !request.personConfirmed()) {
            throw new BusinessException("생년월일이나 성별이 같다고 확인되지 않았습니다. 본인임을 확인했다고 표시한 뒤 반영해 주세요.");
        }
        String before = patient.getPatientName();
        patientService.changeName(userId, change.getPatientNo(), request.currentName(), change.getReceivedName());
        change.apply(userId, before);
        repository.saveAndFlush(change);
        record(userId, "HL7_PATIENT_APPLY", change, request.personConfirmed());
    }

    @Transactional
    public void reject(Long userId, Long changeId, RejectPatientChangeRequest request) {
        Hl7PatientChangeEntity change = pending(changeId);
        change.reject(userId, request.reason().strip());
        repository.saveAndFlush(change);
        record(userId, "HL7_PATIENT_REJECT", change, false);
    }

    private Hl7PatientChangeEntity pending(Long changeId) {
        Hl7PatientChangeEntity change = repository.findForDecision(changeId, TenantContext.requireTenantId())
                .orElseThrow(PatientChangeService::notFound);
        if (change.getStatus() != PatientChangeStatus.PENDING) {
            throw new DuplicateException("이미 확인이 끝난 기록입니다. 목록을 새로 고쳐 주세요.");
        }
        return change;
    }

    private void record(Long userId, String action, Hl7PatientChangeEntity change, boolean personConfirmed) {
        auditService.logAuditRequired(userId, action, AUDIT_ENTITY, String.valueOf(change.getChangeId()), null,
                Map.of("messageId", change.getMessageId(), "institution", change.getInttCd(), "status", change.getStatus().name(),
                        "patientNo", change.getPatientNo() == null ? "" : change.getPatientNo(), "personConfirmed", personConfirmed), null, null);
    }

    private PatientChangeBlock blockOf(Hl7PatientChangeEntity change, PatientEntity patient) {
        if (change.getPatientNo() == null) {
            return PatientChangeBlock.IDENTITY_UNCLEAR;
        }
        if (patient == null) {
            return PatientChangeBlock.PATIENT_NOT_FOUND;
        }
        if (change.getReceivedName() == null || UnreadableValue.is(change.getReceivedName())) {
            return PatientChangeBlock.NAME_UNCLEAR;
        }
        PatientComparison comparison = PatientComparison.of(change, patient);
        if (comparison.personUnclear()) {
            return PatientChangeBlock.PERSON_UNCLEAR;
        }
        if (change.getSentAt() == null) {
            return PatientChangeBlock.ORDER_UNCLEAR;
        }
        if (repository.existsNewer(change.getInttCd(), change.getPatientNo(), change.getSentAt(), change.getChangeId())) {
            return PatientChangeBlock.NEWER_RECEIVED;
        }
        return comparison.name() == PatientChangeMatch.SAME ? PatientChangeBlock.SAME_NAME : null;
    }

    private PatientChangeDetail detail(Hl7PatientChangeEntity change, PatientEntity patient) {
        PatientComparison comparison = patient == null ? null : PatientComparison.of(change, patient);
        PatientChangeBlock block = change.getStatus() == PatientChangeStatus.PENDING ? blockOf(change, patient) : null;
        return new PatientChangeDetail(change.getChangeId(), change.getStatus(), change.getPatientNo(),
                patient == null ? null : new PatientChangeDetail.Person(patient.getPatientName(), patient.getPatientBirth(),
                        PatientComparison.genderOf(patient)),
                new PatientChangeDetail.Person(change.getReceivedName(), change.birth(), change.getReceivedGender()),
                comparison == null ? PatientChangeMatch.MISSING : comparison.birth(),
                comparison == null ? PatientChangeMatch.MISSING : comparison.gender(),
                comparison != null && comparison.needsConfirmation(), block, block == null ? null : block.getMessage(),
                change.getSentAt(), change.getCreatedAt(), change.getPreviousName(), change.getRejectReason(),
                change.getDecidedBy(), change.getDecidedAt());
    }

    private static NotFoundException notFound() {
        return new NotFoundException("받은 환자 정보의 확인 기록을 찾을 수 없습니다.");
    }
}
