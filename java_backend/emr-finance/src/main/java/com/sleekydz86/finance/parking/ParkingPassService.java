package com.sleekydz86.finance.parking;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity;
import com.sleekydz86.emrclinical.diagnosis.repository.DiagnosisCertificateRepository;
import com.sleekydz86.finance.certfee.CertificateFeeEntity;
import com.sleekydz86.finance.certfee.CertificateFeeRepository;
import com.sleekydz86.finance.certfee.CertificateFeeService;
import com.sleekydz86.finance.common.BusinessClock;
import com.sleekydz86.finance.permission.FinancePermissionPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class ParkingPassService {

    public static final int DEFAULT_EXEMPT_MINUTES = 120;
    public static final String DEFAULT_POLICY_VERSION = "DEFAULT:120MIN:SAME_DAY";
    static final String AUDIT_ENTITY = "ParkingPass";
    private static final int MAX_REASON = 200;

    private final ParkingPassRepository passRepository;
    private final ParkingIncidentRepository incidentRepository;
    private final DiagnosisCertificateRepository certificateRepository;
    private final CertificateFeeRepository feeRepository;
    private final BlindIndexService blindIndexService;
    private final AuditService auditService;
    private final FinancePermissionPolicy permissionPolicy;
    private final BusinessClock clock;

    @Transactional
    public ParkingPassEntity issue(Long userId, Long certificateId, String vehicleNo) {
        String inttCd = TenantContext.requireTenantId();
        if (certificateId == null) {
            throw new ValidationException("진단서 번호가 필요합니다.");
        }
        DiagnosisCertificateEntity certificate = certificateRepository.findByIdAndInttCdForShare(certificateId, inttCd)
                .orElseThrow(() -> new NotFoundException("진단서를 찾을 수 없습니다."));
        if (certificate.getStatus() == DiagnosisCertificateEntity.CertificateStatus.REVOKED) {
            throw new BusinessException("취소된 진단서로는 주차 면제권을 발급할 수 없습니다.");
        }
        CertificateFeeEntity fee = feeRepository
                .findByCertificateForShare(inttCd, CertificateFeeService.DOC_DIAGNOSIS, certificateId)
                .orElseThrow(() -> new BusinessException("진단서 수수료 수납이 확인되지 않아 면제권을 발급할 수 없습니다."));
        if (!fee.isSettled()) {
            throw new BusinessException("진단서 수수료 수납이 완료되거나 면제된 뒤에만 면제권을 발급할 수 있습니다.");
        }
        String normalized = VehicleNumber.normalize(vehicleNo);
        String hmac = blindIndexService.hmacVehicleNo(inttCd, normalized);
        LocalDateTime now = clock.now();
        LocalDate today = now.toLocalDate();
        Long patientNo = certificate.getPatient().getPatientNoValue();
        if (passRepository.existsBySourceOnceKey(ParkingPassEntity.sourceOnceKey(inttCd, certificateId))) {
            throw new DuplicateException("이 진단서로는 이미 주차 면제권이 발급되었습니다.");
        }
        if (passRepository.existsByActivePatientDayKey(ParkingPassEntity.patientDayKey(inttCd, patientNo, today))) {
            throw new DuplicateException("같은 환자에게 오늘 이미 발급된 주차 면제권이 있습니다.");
        }
        if (passRepository.existsByActiveVehicleDayKey(ParkingPassEntity.vehicleDayKey(inttCd, hmac, today))) {
            throw new DuplicateException("같은 차량으로 오늘 이미 발급된 주차 면제권이 있습니다.");
        }
        ParkingPassEntity pass = ParkingPassEntity.issue(inttCd, certificateId, certificate.getCertificateNumber(),
                patientNo, normalized, hmac, VehicleNumber.mask(normalized), DEFAULT_EXEMPT_MINUTES, today,
                today.plusDays(1).atStartOfDay(), clock.zone().getId(), DEFAULT_POLICY_VERSION, userId, now);
        try {
            pass = passRepository.saveAndFlush(pass);
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateException("이미 발급된 주차 면제권이 있습니다.");
        }
        audit(userId, "PARKING_PASS_ISSUE", pass.getPassId(), "certificateNo=" + pass.getCertificateNumber());
        return pass;
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public ParkingPassEntity use(Long userId, Long passId, Long version) {
        String inttCd = TenantContext.requireTenantId();
        if (version == null) {
            throw new ValidationException("버전이 필요합니다.");
        }
        Long certificateId = passRepository.findCertificateId(passId, inttCd)
                .orElseThrow(() -> new NotFoundException("주차 면제권을 찾을 수 없습니다."));
        DiagnosisCertificateEntity certificate = certificateRepository
                .findByIdAndInttCdForShare(certificateId, inttCd).orElse(null);
        CertificateFeeEntity fee = feeRepository
                .findByCertificateForShare(inttCd, CertificateFeeService.DOC_DIAGNOSIS, certificateId)
                .orElse(null);
        ParkingPassEntity pass = passRepository.findByIdAndInttCdForUpdate(passId, inttCd)
                .orElseThrow(() -> new NotFoundException("주차 면제권을 찾을 수 없습니다."));
        if (!pass.getVersion().equals(version)) {
            throw new DuplicateException("다른 사용자가 먼저 수정했습니다. 새로 고친 뒤 다시 시도해 주세요.");
        }
        if (pass.getStatus() != ParkingPassStatus.ISSUED) {
            throw new BusinessException("발급 상태의 면제권만 사용할 수 있습니다.");
        }
        LocalDateTime now = clock.now();
        if (!now.isBefore(pass.getValidUntil())) {
            if (passRepository.expireOne(passId, inttCd, now) > 0) {
                auditSystem("PARKING_PASS_AUTO_EXPIRE", inttCd, passId, ParkingPassStatus.ISSUED,
                        ParkingPassStatus.EXPIRED, "유효기간 경과 사용 시도 감지", now);
            }
            throw new BusinessException("유효기간이 지난 면제권입니다.");
        }
        if (certificate == null || certificate.getStatus() == DiagnosisCertificateEntity.CertificateStatus.REVOKED) {
            if (passRepository.cancelIssued(passId, inttCd, now, "진단서 취소 감지") > 0) {
                auditSystem("PARKING_PASS_AUTO_CANCEL", inttCd, passId, ParkingPassStatus.ISSUED,
                        ParkingPassStatus.CANCELLED, "진단서 취소 감지", now);
            }
            throw new BusinessException("취소된 진단서의 면제권이라 사용할 수 없습니다.");
        }
        if (fee == null || !fee.isSettled()) {
            if (passRepository.cancelIssued(passId, inttCd, now, "수수료 취소 또는 환불 감지") > 0) {
                auditSystem("PARKING_PASS_AUTO_CANCEL", inttCd, passId, ParkingPassStatus.ISSUED,
                        ParkingPassStatus.CANCELLED, "수수료 취소 또는 환불 감지", now);
            }
            throw new BusinessException("수수료가 취소 또는 환불되어 면제권을 사용할 수 없습니다.");
        }
        if (passRepository.markUsed(passId, inttCd, version, userId, now) == 0) {
            throw new DuplicateException("다른 사용자가 먼저 처리했습니다. 새로 고친 뒤 다시 시도해 주세요.");
        }
        audit(userId, "PARKING_PASS_USE", passId, "certificateNo=" + pass.getCertificateNumber());
        return get(passId);
    }

    @Transactional
    public ParkingPassEntity cancel(Long userId, Long passId, Long version, String reason) {
        String inttCd = TenantContext.requireTenantId();
        if (version == null) {
            throw new ValidationException("버전이 필요합니다.");
        }
        if (reason == null || reason.isBlank() || reason.length() > MAX_REASON) {
            throw new ValidationException("사유는 1자에서 200자여야 합니다.");
        }
        get(passId);
        if (passRepository.cancel(passId, inttCd, version, userId, clock.now(), reason.strip()) == 0) {
            throw conflictOrInvalid(passId, version, "발급 상태의 면제권만 취소할 수 있습니다.");
        }
        audit(userId, "PARKING_PASS_CANCEL", passId, "reason=" + reason.strip());
        return get(passId);
    }

    @Transactional
    public ParkingPassEntity correctVehicle(Long userId, Long passId, Long version, String vehicleNo, String reason) {
        String inttCd = TenantContext.requireTenantId();
        if (version == null) {
            throw new ValidationException("버전이 필요합니다.");
        }
        if (reason == null || reason.isBlank() || reason.length() > MAX_REASON) {
            throw new ValidationException("사유는 1자에서 200자여야 합니다.");
        }
        String normalized = VehicleNumber.normalize(vehicleNo);
        String hmac = blindIndexService.hmacVehicleNo(inttCd, normalized);
        ParkingPassEntity pass = passRepository.findByIdAndInttCdForUpdate(passId, inttCd)
                .orElseThrow(() -> new NotFoundException("주차 면제권을 찾을 수 없습니다."));
        if (!pass.getVersion().equals(version)) {
            throw new DuplicateException("다른 사용자가 먼저 수정했습니다. 새로 고친 뒤 다시 시도해 주세요.");
        }
        if (pass.getStatus() != ParkingPassStatus.ISSUED) {
            throw new BusinessException("사용 전 발급 상태의 면제권만 차량번호를 정정할 수 있습니다.");
        }
        if (hmac.equals(pass.getVehicleNoHmac())) {
            throw new ValidationException("현재 차량번호와 같습니다.");
        }
        if (passRepository.existsByActiveVehicleDayKey(
                ParkingPassEntity.vehicleDayKey(inttCd, hmac, pass.getPassDate()))) {
            throw new DuplicateException("같은 차량으로 같은 날 이미 발급된 주차 면제권이 있습니다.");
        }
        pass.correctVehicle(normalized, hmac, VehicleNumber.mask(normalized));
        try {
            passRepository.saveAndFlush(pass);
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateException("같은 차량으로 같은 날 이미 발급된 주차 면제권이 있습니다.");
        }
        audit(userId, "PARKING_PASS_VEHICLE_CORRECT", passId, "reason=" + reason.strip());
        return pass;
    }

    @Transactional
    public String viewVehicle(Long userId, Long passId, String reason) {
        if (!permissionPolicy.canViewVehicleNumber(userId)) {
            throw new ForbiddenException("차량번호 원문 조회 권한이 없습니다. 원무 권한 체계가 도입되기 전에는 사용할 수 없습니다.");
        }
        if (reason == null || reason.isBlank() || reason.length() > MAX_REASON) {
            throw new ValidationException("차량번호 원문 조회 사유는 1자에서 200자여야 합니다.");
        }
        ParkingPassEntity pass = get(passId);
        if (pass.isVehiclePurged()) {
            throw new BusinessException("보존 기간이 지나 차량번호 원문이 파기되었습니다.");
        }
        auditService.logRead(userId, "ParkingPassVehicle", String.valueOf(passId), reason.strip());
        return pass.getVehicleNoEnc();
    }

    @Transactional(readOnly = true)
    public ParkingPassEntity get(Long passId) {
        return passRepository.findByIdAndInttCd(passId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("주차 면제권을 찾을 수 없습니다."));
    }

    @Transactional(readOnly = true)
    public Page<ParkingPassEntity> list(LocalDate date, int page, int size) {
        LocalDate target = date == null ? clock.today() : date;
        int safeSize = Math.min(Math.max(size, 1), 100);
        return passRepository.findByInttCdAndPassDateOrderByPassIdDesc(TenantContext.requireTenantId(), target,
                PageRequest.of(Math.max(page, 0), safeSize));
    }

    @Transactional
    public int onCertificateRevoked(String inttCd, Long certificateId) {
        return closeForSource(inttCd, certificateId, "진단서 취소", ParkingIncidentEntity.CERTIFICATE_REVOKED_AFTER_USE);
    }

    @Transactional
    public int onFeeClosed(String inttCd, Long certificateId, String reason) {
        return closeForSource(inttCd, certificateId, "수수료 취소 또는 환불", ParkingIncidentEntity.FEE_CLOSED_AFTER_USE);
    }

    @Transactional
    public ReconcileResult reconcile(String inttCd) {
        LocalDateTime now = clock.now();
        int expired = 0;
        int cancelled = 0;
        for (ParkingPassEntity pass : passRepository.findIssued(inttCd)) {
            if (!now.isBefore(pass.getValidUntil())) {
                if (passRepository.expireOne(pass.getPassId(), inttCd, now) > 0) {
                    expired++;
                    auditSystem("PARKING_PASS_AUTO_EXPIRE", inttCd, pass.getPassId(), ParkingPassStatus.ISSUED,
                            ParkingPassStatus.EXPIRED, "유효기간 경과 대조", now);
                }
                continue;
            }
            DiagnosisCertificateEntity certificate = certificateRepository
                    .findByIdAndInttCd(pass.getCertificateId(), inttCd).orElse(null);
            CertificateFeeEntity fee = feeRepository
                    .findByCertificate(inttCd, CertificateFeeService.DOC_DIAGNOSIS, pass.getCertificateId()).orElse(null);
            boolean certificateBad = certificate == null
                    || certificate.getStatus() == DiagnosisCertificateEntity.CertificateStatus.REVOKED;
            boolean feeBad = fee == null || !fee.isSettled();
            if (certificateBad || feeBad) {
                String reason = certificateBad ? "진단서 취소 대조" : "수수료 상태 대조";
                if (passRepository.cancelIssued(pass.getPassId(), inttCd, now, reason) > 0) {
                    cancelled++;
                    auditSystem("PARKING_PASS_AUTO_CANCEL", inttCd, pass.getPassId(), ParkingPassStatus.ISSUED,
                            ParkingPassStatus.CANCELLED, reason, now);
                }
            }
        }
        return new ReconcileResult(expired, cancelled);
    }

    @Transactional
    public int purgeVehicles(LocalDateTime now, int retentionDays, int batchSize) {
        LocalDateTime cutoff = now.minusDays(retentionDays);
        int purged = 0;
        for (ParkingPassEntity pass : passRepository.findPurgeCandidates(cutoff, PageRequest.of(0, batchSize))) {
            pass.purgeVehicle(now);
            purged++;
        }
        return purged;
    }

    private int closeForSource(String inttCd, Long certificateId, String reason, String incidentType) {
        LocalDateTime now = clock.now();
        int cancelled = 0;
        for (ParkingPassEntity pass : passRepository.findByCertificateForUpdate(inttCd, certificateId)) {
            if (pass.getStatus() == ParkingPassStatus.ISSUED) {
                if (passRepository.cancelIssued(pass.getPassId(), inttCd, now, reason) > 0) {
                    cancelled++;
                    auditSystem("PARKING_PASS_AUTO_CANCEL", inttCd, pass.getPassId(), ParkingPassStatus.ISSUED,
                            ParkingPassStatus.CANCELLED, reason, now);
                }
            } else if (pass.getStatus() == ParkingPassStatus.USED
                    && !incidentRepository.existsByPassIdAndIncidentType(pass.getPassId(), incidentType)) {
                incidentRepository.save(ParkingIncidentEntity.of(inttCd, pass.getPassId(), incidentType, reason, now));
            }
        }
        return cancelled;
    }

    private RuntimeException conflictOrInvalid(Long passId, Long version, String invalidMessage) {
        ParkingPassEntity current = passRepository.findByIdAndInttCd(passId, TenantContext.requireTenantId())
                .orElse(null);
        if (current == null) {
            return new NotFoundException("주차 면제권을 찾을 수 없습니다.");
        }
        if (!current.getVersion().equals(version)) {
            return new DuplicateException("다른 사용자가 먼저 수정했습니다. 새로 고친 뒤 다시 시도해 주세요.");
        }
        return new BusinessException(invalidMessage);
    }

    private void auditSystem(String action, String inttCd, Long passId, ParkingPassStatus from, ParkingPassStatus to,
                             String reason, LocalDateTime at) {
        java.util.Map<String, Object> after = new java.util.LinkedHashMap<>();
        after.put("actor", "SYSTEM");
        after.put("inttCd", inttCd);
        after.put("passId", passId);
        after.put("from", from.name());
        after.put("to", to.name());
        after.put("reason", reason);
        after.put("at", at.toString());
        auditService.logAuditRequired(CertificateFeeService.SYSTEM_USER_ID, action, AUDIT_ENTITY, String.valueOf(passId),
                null, after, null, null);
    }

    private void audit(Long userId, String action, Long passId, String detail) {
        auditService.logAuditRequired(userId, action, AUDIT_ENTITY, String.valueOf(passId), null, detail, null, null);
    }

    public record ReconcileResult(int expired, int cancelled) {
    }
}
