package com.sleekydz86.care.document.service;

import com.sleekydz86.care.document.entity.DocumentStatus;
import com.sleekydz86.care.document.entity.DocumentVersionEntity;
import com.sleekydz86.care.document.entity.MedicalDocumentEntity;
import com.sleekydz86.care.document.repository.DocumentVersionRepository;
import com.sleekydz86.care.document.repository.MedicalDocumentRepository;
import com.sleekydz86.care.document.storage.DocumentObjectStorage;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class DocumentService {

    private final MedicalDocumentRepository documentRepository;
    private final DocumentVersionRepository versionRepository;
    private final DocumentObjectStorage storage;
    private final PatientRepository patientRepository;
    private final TreatmentRepository treatmentRepository;
    private final AuditService auditService;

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
        patientRepository.findByPatientNoAndInttCd(patientNo, inttCd)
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
        MedicalDocumentEntity document = findDocument(documentId);
        return addVersion(document, contentType, content, userId);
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
        storage.put(objectKey, content, contentType);
        DocumentVersionEntity version = versionRepository.save(DocumentVersionEntity.of(
                document, versionNo, sha256(content), objectKey, contentType, content.length, userId));
        document.moveToVersion(versionNo);
        return version;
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
