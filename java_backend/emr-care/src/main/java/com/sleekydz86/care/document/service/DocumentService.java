package com.sleekydz86.care.document.service;

import com.sleekydz86.care.consent.repository.ConsentInstanceRepository;
import com.sleekydz86.care.document.entity.DocumentStatus;
import com.sleekydz86.care.document.entity.DocumentVersionEntity;
import com.sleekydz86.care.document.entity.MedicalDocumentEntity;
import com.sleekydz86.care.document.repository.DocumentVersionRepository;
import com.sleekydz86.care.document.repository.MedicalDocumentRepository;
import com.sleekydz86.core.file.storage.DocumentObjectStorage;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentService {

    private final MedicalDocumentRepository documentRepository;
    private final DocumentVersionRepository versionRepository;
    private final DocumentObjectStorage storage;
    private final PatientRepository patientRepository;
    private final TreatmentRepository treatmentRepository;
    private final AuditService auditService;
    private final ConsentInstanceRepository consentRepository;

    @Transactional
    public DocumentVersionEntity upload(Long patientNo, Long encounterId, String documentType,
                                        String contentType, byte[] content, Long userId) {
        if (patientNo == null) {
            throw new ValidationException("환자 번호는 필수입니다.");
        }
        if (documentType == null || documentType.isBlank()) {
            throw new ValidationException("문서 종류는 필수입니다.");
        }
        DocumentFileValidator.validate(contentType, content);
        String inttCd = TenantContext.requireTenantId();
        patientRepository.findForNewRecord(patientNo, inttCd)
                .orElseThrow(() -> new NotFoundException("환자를 찾을 수 없습니다. PatientNo: " + patientNo));
        if (encounterId != null && !treatmentRepository.existsByIdAndInttCdAndPatientNo(encounterId, inttCd, patientNo)) {
            throw new NotFoundException("진료를 찾을 수 없습니다. EncounterId: " + encounterId);
        }
        MedicalDocumentEntity document = documentRepository.save(
                MedicalDocumentEntity.create(inttCd, patientNo, encounterId, documentType, userId));
        return addVersion(document, contentType, content, userId);
    }

    @Transactional
    public DocumentVersionEntity uploadNewVersion(Long documentId, String contentType, byte[] content, Long userId) {
        DocumentFileValidator.validate(contentType, content);
        MedicalDocumentEntity document = lockDocument(documentId);
        if (consentRepository.existsByDocumentId(documentId)) {
            throw new BusinessException("확정한 동의서의 문서에는 파일을 올릴 수 없습니다. 동의서 정정을 이용해 주세요.");
        }
        return addVersion(document, contentType, content, userId);
    }

    @Transactional
    public DocumentVersionEntity addCorrectedConsent(Long documentId, byte[] pdf, Long userId) {
        return addVersion(lockDocument(documentId), "application/pdf", pdf, userId);
    }

    @Transactional
    public Page<MedicalDocumentEntity> list(Long userId, Long patientNo, Pageable pageable) {
        String inttCd = TenantContext.requireTenantId();
        patientRepository.findByPatientNoAndInttCd(patientNo, inttCd)
                .orElseThrow(() -> new NotFoundException("환자를 찾을 수 없습니다. PatientNo: " + patientNo));
        Page<MedicalDocumentEntity> documents = documentRepository.findByPatientNoAndInttCdAndStatusOrderByDocumentIdDesc(
                patientNo, inttCd, DocumentStatus.ACTIVE, pageable);
        auditService.logRead(userId, "DocumentList", String.valueOf(patientNo), null);
        return documents;
    }

    @Transactional
    public void discard(Long userId, Long documentId, String reason) {
        MedicalDocumentEntity document = lockDocument(documentId);
        if (consentRepository.existsByDocumentId(documentId)) {
            throw new BusinessException("확정한 동의서의 문서는 폐기할 수 없습니다. 동의서 정정을 이용해 주세요.");
        }
        document.discard();
        auditService.logAuditRequired(userId, "DOCUMENT_DISCARD", "Document", String.valueOf(documentId),
                "status=ACTIVE", "status=DISCARDED version=" + document.getCurrentVersion() + " reason=" + reason.strip(),
                null, null);
    }

    @Transactional
    public DocumentContent read(Long userId, Long documentId, Integer versionNo, String reason) {
        MedicalDocumentEntity document = findDocument(documentId);
        int target = versionNo == null ? document.getCurrentVersion() : versionNo;
        DocumentVersionEntity version = versionRepository.findByDocumentAndVersionNo(document, target)
                .orElseThrow(() -> new NotFoundException("문서 버전을 찾을 수 없습니다."));
        byte[] content = storage.get(version.getObjectKey());
        if (!sha256(content).equals(version.getSha256())) {
            throw new BusinessException("저장된 문서가 원본과 다릅니다. 파일이 바뀌었을 수 있습니다.");
        }
        auditService.logRead(userId, "Document", String.valueOf(documentId), reason);
        return new DocumentContent(content, version.getContentType(), version.getVersionNo());
    }

    private DocumentVersionEntity addVersion(MedicalDocumentEntity document, String contentType,
                                             byte[] content, Long userId) {
        int versionNo = document.nextVersionNo();
        String objectKey = "documents/%s/%d/%d/v%d-%s".formatted(
                document.getInttCd(), document.getPatientNo(), document.getDocumentId(), versionNo, UUID.randomUUID());
        removeFileIfRolledBack(objectKey);
        storage.put(objectKey, content, contentType);
        DocumentVersionEntity version = versionRepository.save(DocumentVersionEntity.of(
                document, versionNo, sha256(content), objectKey, contentType, content.length, userId));
        document.moveToVersion(versionNo);
        return version;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lockVersion(Long documentId, int versionNo) {
        int stored = documentRepository.lockCurrentVersion(documentId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("문서를 찾을 수 없습니다."));
        if (stored != versionNo) {
            throw new BusinessException("확정하는 사이에 동의서 문서가 바뀌었습니다. 다시 확정해 주세요.");
        }
    }

    private void removeFileIfRolledBack(String objectKey) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_ROLLED_BACK) {
                    return;
                }
                try {
                    storage.delete(objectKey);
                } catch (RuntimeException e) {
                    log.warn("저장이 취소된 문서 파일을 지우지 못했습니다 종류={}", e.getClass().getSimpleName());
                }
            }
        });
    }

    private MedicalDocumentEntity lockDocument(Long documentId) {
        return documentRepository.lockForChange(documentId, TenantContext.requireTenantId(), DocumentStatus.ACTIVE)
                .orElseThrow(() -> new NotFoundException("문서를 찾을 수 없습니다."));
    }

    private MedicalDocumentEntity findDocument(Long documentId) {
        String inttCd = TenantContext.requireTenantId();
        return documentRepository.findByDocumentIdAndInttCdAndStatus(documentId, inttCd, DocumentStatus.ACTIVE)
                .orElseThrow(() -> new NotFoundException("문서를 찾을 수 없습니다."));
    }

    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
