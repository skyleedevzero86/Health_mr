package com.sleekydz86.emrclinical.diagnosis.service;

import com.sleekydz86.domain.common.page.StablePage;
import com.sleekydz86.domain.common.tenant.CancelReason;
import com.sleekydz86.domain.common.tenant.MedicalActGuard;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.emrclinical.diagnosis.dto.DiagnosisCertificateCreateRequest;
import com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity;
import com.sleekydz86.emrclinical.diagnosis.entity.KcdCodeEntity;
import com.sleekydz86.emrclinical.diagnosis.repository.DiagnosisCertificateRepository;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.diagnosis.numbering.DiagnosisCertificateNumberIssuer;
import com.sleekydz86.emrclinical.treatment.service.ClinicalCancelListener;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DiagnosisCertificateService {

    private final DiagnosisCertificateRepository certificateRepository;
    private final KcdCodeService kcdCodeService;
    private final PatientRepository patientRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;

    private final DiagnosisCertificateNumberIssuer numberIssuer;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.sleekydz86.core.event.publisher.EventPublisher eventPublisher;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private List<ClinicalCancelListener> cancelListeners = List.of();

    @Transactional
    public DiagnosisCertificateEntity issue(Long userId, DiagnosisCertificateCreateRequest request) {
        MedicalActGuard.requireClinician();
        String institution = TenantContext.requireTenantId();

        PatientEntity patient = patientRepository.findByPatientNoAndInttCd(request.getPatientId(), institution)
                .orElseThrow(() -> new NotFoundException("환자를 찾을 수 없습니다: " + request.getPatientId()));

        UserEntity doctor = userRepository.findById(request.getDoctorId())
                .orElseThrow(() -> new NotFoundException("의사를 찾을 수 없습니다: " + request.getDoctorId()));
        if (doctor.getRole() != RoleType.DOCTOR) {
            throw new ForbiddenException("의사만 진단서를 발급할 수 있습니다.");
        }
        if (userId == null || !userId.equals(doctor.getId())) {
            throw new ForbiddenException("본인 명의로만 진단서를 발급할 수 있습니다.");
        }

        KcdCodeEntity kcdCode = kcdCodeService.findByCode(request.getKcdCode());

        DiagnosisCertificateEntity certificate = DiagnosisCertificateEntity.builder()
                .certificateNumber(numberIssuer.issue(institution, java.time.LocalDate.now()))
                .patient(patient)
                .doctor(doctor)
                .kcdCode(kcdCode)
                .diagnosisName(request.getDiagnosisName())
                .diagnosisDate(request.getDiagnosisDate())
                .clinicalFindings(request.getClinicalFindings())
                .purpose(request.getPurpose())
                .issuedAt(LocalDateTime.now())
                .build();
        certificate.setInttCd(institution);

        return certificateRepository.save(certificate);
    }

    @Transactional
    public DiagnosisCertificateEntity readById(Long userId, Long id, String reason) {
        DiagnosisCertificateEntity certificate = findById(id);
        auditService.logRead(userId, "DiagnosisCertificate", String.valueOf(id), reason);
        return certificate;
    }

    @Transactional
    public DiagnosisCertificateEntity readByCertificateNumber(Long userId, String number, String reason) {
        DiagnosisCertificateEntity certificate = findByCertificateNumber(number);
        auditService.logRead(userId, "DiagnosisCertificate", String.valueOf(certificate.getCertificateId()), reason);
        return certificate;
    }

    @Transactional
    public Page<DiagnosisCertificateEntity> readByPatient(Long userId, Long patientId, Pageable pageable, String reason) {
        Page<DiagnosisCertificateEntity> certificates = findByPatient(patientId, pageable);
        auditService.logRead(userId, "DiagnosisCertificate", "patient:" + patientId, reason);
        return certificates;
    }

    @Transactional
    public Page<DiagnosisCertificateEntity> readByDoctor(Long userId, Long doctorId, Pageable pageable, String reason) {
        Page<DiagnosisCertificateEntity> certificates = findByDoctor(doctorId, pageable);
        auditService.logRead(userId, "DiagnosisCertificate", "doctor:" + doctorId, reason);
        return certificates;
    }

    public DiagnosisCertificateEntity findById(Long id) {
        return certificateRepository.findByIdAndInttCd(id, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("진단서를 찾을 수 없습니다: " + id));
    }

    public DiagnosisCertificateEntity findByCertificateNumber(String number) {
        return certificateRepository.findByCertificateNumberAndInttCd(number, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("진단서를 찾을 수 없습니다: " + number));
    }

    public Page<DiagnosisCertificateEntity> findByPatient(Long patientId, Pageable pageable) {
        return certificateRepository.findByPatient_IdAndInttCd(patientId, TenantContext.requireTenantId(), StablePage.of(pageable, DiagnosisCertificateEntity.class, "certificateId"));
    }

    public Page<DiagnosisCertificateEntity> findByDoctor(Long doctorId, Pageable pageable) {
        return certificateRepository.findByDoctor_IdAndInttCd(doctorId, TenantContext.requireTenantId(), StablePage.of(pageable, DiagnosisCertificateEntity.class, "certificateId"));
    }

    @Transactional
    public DiagnosisCertificateEntity lock(Long certificateId) {
        return certificateRepository.findByIdAndInttCdForUpdate(certificateId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("진단서를 찾을 수 없습니다: " + certificateId));
    }

    @Transactional
    public void revoke(Long actorId, Long certificateId, String reason) {
        String revokeReason = CancelReason.require(reason);
        DiagnosisCertificateEntity certificate = lock(certificateId);
        if (certificate.getStatus() == DiagnosisCertificateEntity.CertificateStatus.REVOKED) {
            return;
        }
        certificate.revoke();
        auditService.logAuditRequired(actorId, "UPDATE", "DiagnosisCertificate", String.valueOf(certificateId),
                "발급", "폐기 사유 " + revokeReason, null, null);
        cancelListeners.forEach(listener -> listener.certificateRevoked(actorId, certificateId, revokeReason));
        if (eventPublisher != null) {
            eventPublisher.publish(new com.sleekydz86.core.event.domain.DiagnosisCertificateRevokedEvent(
                    certificate.getInttCd(), certificate.getCertificateId(), certificate.getCertificateNumber()));
        }
    }
}
