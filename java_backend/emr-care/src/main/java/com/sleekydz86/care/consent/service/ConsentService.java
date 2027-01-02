package com.sleekydz86.care.consent.service;

import com.sleekydz86.domain.common.tenant.MedicalActGuard;
import com.fasterxml.jackson.core.type.TypeReference;
import com.sleekydz86.care.consent.dto.CheckDef;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.care.consent.dto.ConsentResponse;
import com.sleekydz86.care.consent.dto.ExplanationRequest;
import com.sleekydz86.care.consent.dto.IssueRequest;
import com.sleekydz86.care.consent.dto.SectionDef;
import com.sleekydz86.care.consent.dto.SignRequest;
import com.sleekydz86.care.consent.dto.StaffEntry;
import com.sleekydz86.care.consent.entity.ConsentInstanceEntity;
import com.sleekydz86.care.consent.entity.ConsentSignatureEntity;
import com.sleekydz86.care.consent.entity.ConsentStatus;
import com.sleekydz86.care.consent.entity.ConsentTemplateEntity;
import com.sleekydz86.care.consent.entity.ConsentTemplateStatus;
import com.sleekydz86.care.consent.repository.ConsentInstanceRepository;
import com.sleekydz86.care.consent.repository.ConsentSignatureRepository;
import com.sleekydz86.care.consent.repository.ConsentTemplateRepository;
import com.sleekydz86.care.document.entity.DocumentVersionEntity;
import com.sleekydz86.care.document.service.DocumentContent;
import com.sleekydz86.care.document.service.DocumentService;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.util.Iterator;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ConsentService {

    public static final String DOCUMENT_TYPE = "CONSENT_FORM";
    private static final String AUDIT_ENTITY = "CONSENT";
    private static final String CONSENT_NOT_FOUND = "동의서를 찾을 수 없습니다.";
    private static final long STALE_CONFIRM_MINUTES = 5;
    private static final int MAX_FIELD_LENGTH = 2000;
    private static final String FORM_KEY = "pastHistory";
    private static final Set<String> HISTORY_KEYS = Set.of(FORM_KEY, "asthma", "constitution", "allergy",
            "bloodPressure", "diabetes", "heartDisease", "bleeding", "drugAccident", "narcoticAccident");
    private static final int MAX_STAFF = 20;
    private static final int MAX_SIGNATURE_BYTES = 300 * 1024;
    private static final int MAX_SIGNATURE_BASE64_CHARS = 410_000;
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 0x50, 0x4E, 0x47};
    private static final TypeReference<Map<String, Boolean>> CHECK_MAP = new TypeReference<>() {
    };
    private static final TypeReference<Explanation> EXPLANATION = new TypeReference<>() {
    };

    private final ConsentInstanceRepository instanceRepository;
    private final ConsentSignatureRepository signatureRepository;
    private final ConsentTemplateRepository templateRepository;
    private final ConsentTemplateService templateService;
    private final ConsentPdfRenderer pdfRenderer;
    private final DocumentService documentService;
    private final PatientRepository patientRepository;
    private final TreatmentRepository treatmentRepository;
    private final UserRepository userRepository;
    private final InstitutionService institutionService;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    record Explanation(Map<String, String> fields, List<StaffEntry> staff) {
    }

    @Transactional
    public ConsentResponse issue(Long userId, IssueRequest request) {
        MedicalActGuard.requireClinician();
        if (request == null || request.patientNo() == null || request.templateCode() == null) {
            throw new ValidationException("환자 번호와 양식 코드가 필요합니다.");
        }
        patientRepository.findForNewRecord(request.patientNo(), TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("환자를 찾을 수 없습니다."));
        if (request.treatmentId() != null
                && !treatmentRepository.existsByTreatmentIdAndPatientNo(request.treatmentId(), request.patientNo())) {
            throw new ValidationException("진료 번호가 해당 환자의 진료가 아닙니다.");
        }
        ConsentTemplateEntity template = templateRepository
                .findFirstByTemplateCodeAndStatusOrderByVersionNoDesc(request.templateCode(), ConsentTemplateStatus.PUBLISHED)
                .orElseThrow(() -> new BusinessException("배포된 양식이 없습니다."));
        ConsentInstanceEntity saved = instanceRepository.saveAndFlush(
                ConsentInstanceEntity.issue(template, request.patientNo(), request.treatmentId(), userId, null, null));
        audit(userId, "CONSENT_ISSUE", saved.getConsentId(), "template=" + template.getTemplateCode() + " v" + template.getVersionNo());
        return toResponse(saved);
    }

    @Transactional
    public ConsentResponse recordExplanation(Long userId, Long consentId, ExplanationRequest request) {
        MedicalActGuard.requireClinician();
        ConsentInstanceEntity consent = find(consentId);
        ConsentTemplateEntity template = templateService.find(consent.getTemplateId());
        if (request == null || request.fields() == null) {
            throw new ValidationException("설명 내용이 비어 있습니다.");
        }
        for (SectionDef section : ConsentTemplateService.sections(template)) {
            String value = request.fields().get(section.key());
            if (value == null || value.isBlank()) {
                throw new ValidationException("설명 항목이 비어 있습니다: " + section.label());
            }
            if (value.length() > MAX_FIELD_LENGTH) {
                throw new ValidationException("설명 항목은 " + MAX_FIELD_LENGTH + "자 이하여야 합니다: " + section.label());
            }
        }
        List<StaffEntry> staff = request.staff() == null ? List.of() : request.staff();
        if (staff.isEmpty()) {
            throw new ValidationException("참여 의료진을 한 명 이상 적어야 합니다.");
        }
        if (staff.size() > MAX_STAFF) {
            throw new ValidationException("참여 의료진은 " + MAX_STAFF + "명 이하여야 합니다.");
        }
        for (StaffEntry entry : staff) {
            if (entry == null || entry.name() == null || entry.name().isBlank() || entry.name().length() > 100
                    || entry.role() == null || entry.role().isBlank() || entry.role().length() > 100) {
                throw new ValidationException("의료진의 이름과 역할이 올바르지 않습니다.");
            }
        }
        Map<String, String> fields = new LinkedHashMap<>();
        for (SectionDef section : ConsentTemplateService.sections(template)) {
            fields.put(section.key(), request.fields().get(section.key()).strip());
        }
        int updated = instanceRepository.markExplained(consentId,
                ConsentJson.write(new Explanation(fields, staff)), userId, LocalDateTime.now());
        if (updated == 0) {
            throw new BusinessException("발행 상태의 동의서에만 설명을 기록할 수 있습니다.");
        }
        audit(userId, "CONSENT_EXPLAIN", consentId, null);
        return toResponse(find(consentId));
    }

    @Transactional
    public ConsentResponse sign(Long userId, Long consentId, SignRequest request) {
        MedicalActGuard.requireClinician();
        String institution = TenantContext.requireTenantId();
        ConsentInstanceEntity consent = requireInstitution(instanceRepository.findByIdForUpdate(consentId)
                .orElseThrow(() -> new NotFoundException(CONSENT_NOT_FOUND)), institution);
        if (request == null) {
            throw new ValidationException("서명 내용이 비어 있습니다.");
        }
        String signerType = request.signerType();
        if (!"SELF".equals(signerType) && !"PROXY".equals(signerType)) {
            throw new ValidationException("서명한 사람 구분은 본인 또는 대리인이어야 합니다.");
        }
        if (request.signerName() == null || request.signerName().isBlank() || request.signerName().length() > 100) {
            throw new ValidationException("서명한 사람 이름이 필요합니다.");
        }
        String relation = request.signerRelation() == null || request.signerRelation().isBlank()
                ? null : request.signerRelation().strip();
        if ("PROXY".equals(signerType) && (relation == null || relation.length() > 50)) {
            throw new ValidationException("대리인이 서명할 때는 환자와의 관계가 필요합니다.");
        }
        if ("SELF".equals(signerType)) {
            relation = null;
        }
        ConsentTemplateEntity template = templateService.find(consent.getTemplateId());
        Map<String, Boolean> answers = request.checks() == null ? Map.of() : request.checks();
        Map<String, Boolean> stored = new LinkedHashMap<>();
        for (CheckDef check : ConsentTemplateService.checks(template)) {
            boolean answered = Boolean.TRUE.equals(answers.get(check.key()));
            if (check.required() && !answered) {
                throw new ValidationException("필수 확인 항목에 답하지 않았습니다: " + check.text());
            }
            stored.put(check.key(), answered);
        }
        byte[] png = decodeSignature(request.signaturePngBase64());
        String content = contentSha256(consent);
        if (consent.getStatus() == ConsentStatus.ISSUED && content != null) {
            if (request.contentSha256() == null || request.contentSha256().isBlank()) {
                throw new ValidationException("환자가 확인한 설명 내용을 알 수 없습니다. 동의서를 다시 열어 확인한 뒤 서명해 주세요.");
            }
            if (!content.equals(request.contentSha256())) {
                throw new DuplicateException("환자가 확인한 뒤 설명 내용이 바뀌었습니다. 바뀐 설명을 다시 확인한 뒤 서명해 주세요.");
            }
        }
        int updated = instanceRepository.markSigned(consentId, ConsentJson.write(stored), signerType,
                request.signerName().strip(), relation, userId, LocalDateTime.now());
        if (updated == 0) {
            throw new BusinessException("설명 기록이 끝난 발행 상태의 동의서에만 서명을 받을 수 있습니다.");
        }
        try {
            signatureRepository.saveAndFlush(ConsentSignatureEntity.of(consentId, png, sha256(png)));
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException("이미 서명이 저장된 동의서입니다.");
        }
        audit(userId, "CONSENT_SIGN", consentId, "signerType=" + signerType + " content=" + content);
        return toResponse(find(consentId));
    }

    public ConsentResponse confirm(Long userId, Long consentId) {
        MedicalActGuard.requireClinician();
        Long correctsId = transactionTemplate.execute(status -> {
            ConsentInstanceEntity before = find(consentId);
            LocalDateTime now = LocalDateTime.now();
            if (instanceRepository.markConfirmed(consentId, userId, now) == 0
                    && instanceRepository.reclaimStaleConfirm(consentId, userId, now,
                    now.minusMinutes(STALE_CONFIRM_MINUTES)) == 0) {
                throw new BusinessException("서명이 끝난 동의서만 확정할 수 있습니다. 이미 확정했을 수도 있습니다.");
            }
            if (before.getCorrectsConsentId() != null && find(before.getCorrectsConsentId()).getStatus()
                    != ConsentStatus.CONFIRMED) {
                throw new BusinessException("정정 대상 동의서가 확정 상태가 아닙니다.");
            }
            return before.getCorrectsConsentId() == null ? Long.valueOf(0L) : before.getCorrectsConsentId();
        });
        boolean isCorrection = correctsId != null && correctsId != 0L;
        DocumentVersionEntity version;
        try {
            ConsentInstanceEntity consent = find(consentId);
            byte[] pdf = transactionTemplate.execute(status -> pdfRenderer.render(buildPdfModel(consent, userId)));
            if (!isCorrection) {
                version = documentService.upload(consent.getPatientNo(), null, DOCUMENT_TYPE,
                        "application/pdf", pdf, userId);
            } else {
                ConsentInstanceEntity original = find(correctsId);
                if (original.getDocumentId() == null) {
                    throw new BusinessException("정정 대상 동의서의 확정 문서가 없습니다.");
                }
                version = documentService.addCorrectedConsent(original.getDocumentId(), pdf, userId);
            }
        } catch (RuntimeException e) {
            transactionTemplate.executeWithoutResult(status -> instanceRepository.revertConfirm(consentId));
            throw e;
        }
        try {
            return transactionTemplate.execute(status -> {
                if (isCorrection && instanceRepository.supersede(correctsId) == 0) {
                    throw new BusinessException("정정 대상 동의서가 확정 상태가 아닙니다.");
                }
                Long documentId = version.getDocument().getDocumentId();
                documentService.lockVersion(documentId, version.getVersionNo());
                if (instanceRepository.attachDocument(consentId, documentId, version.getVersionNo(),
                        version.getSha256()) == 0) {
                    throw new BusinessException("확정 문서를 동의서에 연결하지 못했습니다.");
                }
                audit(userId, "CONSENT_CONFIRM", consentId, "sha256=" + version.getSha256());
                return toResponse(find(consentId));
            });
        } catch (RuntimeException e) {
            transactionTemplate.executeWithoutResult(status -> instanceRepository.revertConfirm(consentId));
            throw e;
        }
    }

    @Transactional
    public ConsentResponse correct(Long userId, Long consentId, String reason) {
        MedicalActGuard.requireClinician();
        String institution = TenantContext.requireTenantId();
        ConsentInstanceEntity original = requireInstitution(instanceRepository.findByIdForUpdate(consentId)
                .orElseThrow(() -> new NotFoundException(CONSENT_NOT_FOUND)), institution);
        if (reason == null || reason.isBlank() || reason.length() > 200) {
            throw new ValidationException("정정 사유는 1자에서 200자여야 합니다.");
        }
        if (original.getStatus() != ConsentStatus.CONFIRMED || original.getDocumentId() == null) {
            throw new BusinessException("확정이 끝난 동의서만 정정할 수 있습니다.");
        }
        if (instanceRepository.existsByCorrectsConsentIdAndStatusIn(consentId,
                List.of(ConsentStatus.ISSUED, ConsentStatus.SIGNED))
                || instanceRepository.existsByCorrectsConsentIdAndStatusAndDocumentIdIsNull(consentId,
                ConsentStatus.CONFIRMED)) {
            throw new BusinessException("이미 진행 중인 정정본이 있습니다.");
        }
        ConsentTemplateEntity template = templateService.find(original.getTemplateId());
        ConsentInstanceEntity saved = instanceRepository.saveAndFlush(ConsentInstanceEntity.issue(template,
                original.getPatientNo(), original.getTreatmentId(), userId, consentId, reason.strip()));
        audit(userId, "CONSENT_CORRECT", saved.getConsentId(), "corrects=" + consentId + " reason=" + reason.strip());
        return toResponse(saved);
    }

    @Transactional
    public ConsentResponse cancelCorrection(Long userId, Long consentId, String reason) {
        MedicalActGuard.requireClinician();
        ConsentInstanceEntity consent = find(consentId);
        if (reason == null || reason.isBlank() || reason.length() > 200) {
            throw new ValidationException("취소 사유는 1자에서 200자여야 합니다.");
        }
        if (consent.getCorrectsConsentId() == null) {
            throw new BusinessException("정정본만 취소할 수 있습니다.");
        }
        if (instanceRepository.cancelCorrection(consentId) == 0) {
            throw new BusinessException("발행이나 서명 단계의 정정본만 취소할 수 있습니다.");
        }
        audit(userId, "CONSENT_CORRECTION_CANCEL", consentId,
                "corrects=" + consent.getCorrectsConsentId() + " reason=" + reason.strip());
        return toResponse(find(consentId));
    }

    @Transactional
    public ConsentResponse get(Long userId, Long consentId, String reason) {
        ConsentInstanceEntity consent = find(consentId);
        auditService.logRead(userId, AUDIT_ENTITY, String.valueOf(consentId), reason);
        return toResponse(consent);
    }

    @Transactional
    public List<ConsentResponse> listByPatient(Long userId, Long patientNo, String reason) {
        findPatient(patientNo);
        auditService.logRead(userId, AUDIT_ENTITY, "patient:" + patientNo, reason);
        return instanceRepository.findByPatientNoOrderByIssuedAtDesc(patientNo).stream()
                .map(this::toResponse).toList();
    }

    @Transactional
    public List<ConsentResponse> history(Long userId, Long consentId, String reason) {
        ConsentInstanceEntity root = find(consentId);
        while (root.getCorrectsConsentId() != null) {
            root = find(root.getCorrectsConsentId());
        }
        auditService.logRead(userId, AUDIT_ENTITY, "history:" + root.getConsentId(), reason);
        List<ConsentResponse> chain = new ArrayList<>();
        chain.add(toResponse(root));
        ConsentInstanceEntity current = root;
        while (current != null) {
            ConsentInstanceEntity follow = null;
            for (ConsentInstanceEntity child : instanceRepository
                    .findByCorrectsConsentIdOrderByConsentIdAsc(current.getConsentId())) {
                chain.add(toResponse(child));
                if (child.getStatus() != ConsentStatus.CANCELLED) {
                    follow = child;
                }
            }
            current = follow;
        }
        return chain;
    }

    @Transactional
    public DocumentContent pdf(Long userId, Long consentId, String reason) {
        ConsentInstanceEntity consent = find(consentId);
        if (consent.getDocumentId() == null || consent.getDocumentVersion() == null) {
            throw new BusinessException("확정된 문서가 아직 없습니다.");
        }
        auditService.logRead(userId, AUDIT_ENTITY, "pdf:" + consentId, reason);
        return documentService.read(userId, consent.getDocumentId(), consent.getDocumentVersion(), reason);
    }

    private void audit(Long userId, String action, Long consentId, String detail) {
        auditService.logAuditRequired(userId, action, AUDIT_ENTITY, String.valueOf(consentId), null, detail, null, null);
    }

    private ConsentPdfModel buildPdfModel(ConsentInstanceEntity consent, Long confirmerId) {
        ConsentTemplateEntity template = templateService.find(consent.getTemplateId());
        PatientEntity patient = findPatient(consent.getPatientNo());
        Explanation explanation = ConsentJson.read(consent.getExplanationJson(), EXPLANATION);
        Map<String, Boolean> answers = ConsentJson.read(consent.getChecksJson(), CHECK_MAP);
        ConsentSignatureEntity signature = signatureRepository.findByConsentId(consent.getConsentId())
                .orElseThrow(() -> new BusinessException("서명 이미지가 없습니다."));
        boolean hospitalForm = explanation.fields().containsKey(FORM_KEY);
        List<ConsentPdfModel.Line> lines = new ArrayList<>();
        List<ConsentPdfModel.Line> history = new ArrayList<>();
        for (SectionDef section : ConsentTemplateService.sections(template)) {
            ConsentPdfModel.Line line =
                    new ConsentPdfModel.Line(section.label(), explanation.fields().get(section.key()));
            (hospitalForm && HISTORY_KEYS.contains(section.key()) ? history : lines).add(line);
        }
        List<ConsentPdfModel.CheckLine> checks = new ArrayList<>();
        for (CheckDef check : ConsentTemplateService.checks(template)) {
            checks.add(new ConsentPdfModel.CheckLine(check.text(), check.required(),
                    Boolean.TRUE.equals(answers.get(check.key()))));
        }
        String doctorName = userRepository.findById(consent.getExplainedBy())
                .map(user -> user.getName()).orElse("확인 불가");
        return new ConsentPdfModel(template.getTitle(), template.getTemplateCode(), template.getVersionNo(),
                template.getBodyText(), patient.getPatientName(), consent.getPatientNo(), consent.getTreatmentId(),
                lines, explanation.staff(), checks, doctorName, consent.getExplainedAt(), consent.getSignerType(),
                consent.getSignerName(), consent.getSignerRelation(), consent.getSignedAt(),
                signature.getImagePng(), consent.getConfirmedAt(), consent.getConsentId(),
                consent.getCorrectsConsentId(), consent.getCorrectionReason(),
                hospitalForm ? form(patient, explanation, history) : null);
    }

    private ConsentPdfModel.Form form(PatientEntity patient, Explanation explanation,
                                      List<ConsentPdfModel.Line> history) {
        String institutionName = institutionService.getInstitutionEntityByCode(TenantContext.requireTenantId())
                .getInstitutionName();
        return new ConsentPdfModel.Form(institutionName, patient.getPatientGender(),
                maskedRrn(patient), region(patient.getPatientAddress()), explanation.fields(), history);
    }

    private static String maskedRrn(PatientEntity patient) {
        String value = patient.getPatientRrn() == null ? null : patient.getPatientRrn().getValue();
        String digits = value == null ? "" : value.replaceAll("[^0-9]", "");
        return digits.length() == 13 ? digits.substring(0, 6) + "-" + digits.charAt(6) + "******" : "";
    }

    private static String region(String address) {
        if (address == null || address.isBlank()) {
            return "";
        }
        String[] parts = address.strip().split("\\s+");
        int shown = 0;
        for (int i = 0; i < Math.min(3, parts.length); i++) {
            if (parts[i].matches(i == 0 ? ".*[시도군구]" : ".*[시군구]")) {
                shown = i + 1;
            }
        }
        return (String.join(" ", List.of(parts).subList(0, shown)) + " ***").strip();
    }

    private ConsentResponse toResponse(ConsentInstanceEntity consent) {
        Explanation explanation = consent.getExplanationJson() == null ? null
                : ConsentJson.read(consent.getExplanationJson(), EXPLANATION);
        Map<String, Boolean> checks = consent.getChecksJson() == null ? null
                : ConsentJson.read(consent.getChecksJson(), CHECK_MAP);
        return ConsentResponse.of(consent, explanation == null ? null : explanation.fields(),
                explanation == null ? null : explanation.staff(), checks, contentSha256(consent));
    }

    private static String contentSha256(ConsentInstanceEntity consent) {
        return consent.getExplanationJson() == null ? null : sha256(ConsentJson.write(List.of(consent.getConsentId(),
                consent.getTemplateId(), consent.getTemplateVersion(), consent.getExplanationJson())).getBytes(StandardCharsets.UTF_8));
    }

    private ConsentInstanceEntity find(Long consentId) {
        String institution = TenantContext.requireTenantId();
        return requireInstitution(instanceRepository.findById(consentId)
                .orElseThrow(() -> new NotFoundException(CONSENT_NOT_FOUND)), institution);
    }

    private ConsentInstanceEntity requireInstitution(ConsentInstanceEntity consent, String institution) {
        if (patientRepository.findByPatientNoAndInttCd(consent.getPatientNo(), institution).isEmpty()) {
            throw new NotFoundException(CONSENT_NOT_FOUND);
        }
        return consent;
    }

    private PatientEntity findPatient(Long patientNo) {
        return patientRepository.findByPatientNoAndInttCd(patientNo, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("환자를 찾을 수 없습니다."));
    }

    private static byte[] decodeSignature(String base64) {
        if (base64 == null || base64.isBlank()) {
            throw new ValidationException("서명 이미지가 필요합니다.");
        }
        if (base64.length() > MAX_SIGNATURE_BASE64_CHARS) {
            throw new ValidationException("서명 이미지는 300KB 이하여야 합니다.");
        }
        byte[] png;
        try {
            png = Base64.getDecoder().decode(base64.strip());
        } catch (IllegalArgumentException e) {
            throw new ValidationException("서명 이미지 형식이 올바르지 않습니다.");
        }
        if (png.length > MAX_SIGNATURE_BYTES || png.length < PNG_MAGIC.length) {
            throw new ValidationException("서명 이미지는 PNG이며 300KB 이하여야 합니다.");
        }
        for (int i = 0; i < PNG_MAGIC.length; i++) {
            if (png[i] != PNG_MAGIC[i]) {
                throw new ValidationException("서명 이미지는 PNG여야 합니다.");
            }
        }
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(png))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("png");
            if (input == null || !readers.hasNext()) {
                throw new ValidationException("서명 이미지를 읽을 수 없습니다.");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width > 2000 || height > 1000) {
                    throw new ValidationException("서명 이미지가 너무 크거나 올바르지 않습니다.");
                }
                BufferedImage image = reader.read(0);
                if (image == null) {
                    throw new ValidationException("서명 이미지를 읽을 수 없습니다.");
                }
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof ValidationException validation) {
                throw validation;
            }
            throw new ValidationException("서명 이미지를 읽을 수 없습니다.");
        }
        return png;
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
