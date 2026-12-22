package com.sleekydz86.finance.certfee;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity;
import com.sleekydz86.emrclinical.diagnosis.repository.DiagnosisCertificateRepository;
import com.sleekydz86.finance.common.BusinessClock;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.permission.FinancePermissionPolicy;
import com.sleekydz86.finance.type.PaymentMethod;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class CertificateFeeService {

    public static final String DOC_DIAGNOSIS = "DIAGNOSIS";
    static final String AUDIT_ENTITY = "CertificateFee";
    public static final Long SYSTEM_USER_ID = 0L;
    private static final int MAX_REASON = 200;
    private static final int MAX_APPROVAL = 40;

    private final CertificateFeeRepository feeRepository;
    private final PaymentRepository paymentRepository;
    private final DiagnosisCertificateRepository certificateRepository;
    private final FeeAmountProvider amountProvider;
    private final FinancePermissionPolicy permissionPolicy;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;
    private final BusinessClock clock;
    private final CertificateFeeConflictMetrics conflictMetrics;

    @Transactional
    public CertificateFeeEntity bill(Long userId, Long certificateId) {
        String inttCd = TenantContext.requireTenantId();
        if (certificateId == null) {
            throw new ValidationException("진단서 번호가 필요합니다.");
        }
        DiagnosisCertificateEntity certificate;
        try {
            certificate = certificateRepository.findByIdAndInttCdForUpdate(certificateId, inttCd)
                    .orElseThrow(() -> new NotFoundException("진단서를 찾을 수 없습니다."));
        } catch (PessimisticLockingFailureException e) {
            throw lockConflict(e, CertificateFeeConflictMetrics.STAGE_READ);
        }
        requireValidCertificate(certificate);
        FeeAmountProvider.FeeAmount amount = amountProvider.amountFor(inttCd, DOC_DIAGNOSIS)
                .orElseThrow(() -> new BusinessException("제증명 수수료 금액이 설정되지 않아 청구할 수 없습니다."));
        CertificateFeeEntity latest = feeRepository.findByCertificate(inttCd, DOC_DIAGNOSIS, certificateId).orElse(null);
        if (latest != null && latest.getStatus() != CertificateFeeStatus.CANCELLED) {
            conflictMetrics.record(CertificateFeeConflictMetrics.KIND_DUPLICATE_ACTIVE, CertificateFeeConflictMetrics.STAGE_WRITE);
            throw new DuplicateException("이미 유효한 수수료 청구가 있는 진단서입니다.");
        }
        CertificateFeeEntity fee = CertificateFeeEntity.bill(inttCd, DOC_DIAGNOSIS, certificateId,
                certificate.getCertificateNumber(), certificate.getPatient().getPatientNoValue(), amount.amount(),
                amount.policyVersion(), userId, clock.now());
        try {
            fee = feeRepository.saveAndFlush(fee);
        } catch (DataIntegrityViolationException e) {
            conflictMetrics.record(CertificateFeeConflictMetrics.KIND_DUPLICATE_KEY, CertificateFeeConflictMetrics.STAGE_WRITE);
            throw new DuplicateException("이미 수수료가 청구된 진단서입니다.");
        } catch (PessimisticLockingFailureException e) {
            throw lockConflict(e, CertificateFeeConflictMetrics.STAGE_WRITE);
        }
        audit(userId, "CERT_FEE_BILL", fee.getFeeId(), "certificateNo=" + fee.getCertificateNumber()
                + " amount=" + fee.getBilledAmount());
        return fee;
    }

    private DuplicateException lockConflict(PessimisticLockingFailureException e, String stage) {
        LockFailureKind kind = LockFailureKind.of(e);
        conflictMetrics.record(kind.metricValue(), stage);
        log.warn("제증명 수수료 청구 잠금 충돌 kind={} stage={}", kind.metricValue(), stage);
        return new DuplicateException("다른 요청과 동시에 처리되어 청구하지 못했습니다. 새로 고친 뒤 다시 시도해 주세요.", e);
    }

    @Transactional(readOnly = true)
    public CertificateFeeEntity get(Long feeId) {
        return feeRepository.findByIdAndInttCd(feeId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("수수료 청구를 찾을 수 없습니다."));
    }

    @Transactional(readOnly = true)
    public CertificateFeeEntity getByCertificate(Long certificateId) {
        return feeRepository.findByCertificate(TenantContext.requireTenantId(), DOC_DIAGNOSIS, certificateId)
                .orElseThrow(() -> new NotFoundException("수수료 청구를 찾을 수 없습니다."));
    }

    @Transactional
    public CertificateFeeEntity pay(Long userId, Long feeId, Long version, PaymentMethod method, String approvalNumber,
                                    Long paidAmount) {
        String inttCd = TenantContext.requireTenantId();
        if (version == null || method == null || paidAmount == null) {
            throw new ValidationException("버전과 결제 수단과 수납 금액이 필요합니다.");
        }
        String approval = normalizeApproval(method, approvalNumber);
        CertificateFeeEntity fee = get(feeId);
        if (!paidAmount.equals(fee.getBilledAmount())) {
            throw new ValidationException("수납 금액이 청구 금액과 다릅니다.");
        }
        DiagnosisCertificateEntity certificate = certificateRepository
                .findByIdAndInttCd(fee.getCertificateId(), inttCd)
                .orElseThrow(() -> new NotFoundException("진단서를 찾을 수 없습니다."));
        requireValidCertificate(certificate);
        LocalDateTime now = clock.now();
        String approvalKey = null;
        if (approval != null) {
            LocalDateTime dayStart = now.toLocalDate().atStartOfDay();
            if (paymentRepository.existsApproval(inttCd, approval, method, dayStart, dayStart.plusDays(1))) {
                throw new DuplicateException("같은 날 같은 결제 수단으로 이미 사용된 승인 번호입니다.");
            }
            approvalKey = inttCd + ":" + method + ":" + approval + ":" + now.toLocalDate();
        }
        int updated;
        try {
            updated = feeRepository.markPaid(feeId, inttCd, version, method, approval, approvalKey, paidAmount,
                    CertificateFeeEntity.SOURCE_MANUAL_ENTRY, CertificateFeeEntity.VERIFICATION_EXTERNAL_NOT_LINKED,
                    userId, now);
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateException("같은 날 같은 결제 수단으로 이미 사용된 승인 번호입니다.");
        }
        if (updated == 0) {
            throw conflictOrInvalid(feeId, version, "미납 상태의 수수료만 수납할 수 있습니다.");
        }
        audit(userId, "CERT_FEE_PAY", feeId, "method=" + method);
        return get(feeId);
    }

    @Transactional
    public CertificateFeeEntity cancel(Long userId, Long feeId, Long version, String reason) {
        if (!permissionPolicy.canCancelFee(userId)) {
            throw new ForbiddenException("수수료 취소 권한이 없습니다. 권한 체계가 도입되기 전에는 사용할 수 없습니다.");
        }
        return close(userId, feeId, version, reason, List.of(CertificateFeeStatus.UNPAID),
                CertificateFeeStatus.CANCELLED, "CERT_FEE_CANCEL", "미납 상태의 수수료만 취소할 수 있습니다.", true);
    }

    @Transactional
    public CertificateFeeEntity waive(Long userId, Long feeId, Long version, String reason) {
        if (!permissionPolicy.canWaiveFee(userId)) {
            throw new ForbiddenException("수수료 면제 권한이 없습니다. 권한 체계가 도입되기 전에는 사용할 수 없습니다.");
        }
        return close(userId, feeId, version, reason, List.of(CertificateFeeStatus.UNPAID),
                CertificateFeeStatus.WAIVED, "CERT_FEE_WAIVE", "미납 상태의 수수료만 면제할 수 있습니다.", false);
    }

    @Transactional
    public CertificateFeeEntity refund(Long userId, Long feeId, Long version, String reason) {
        if (!permissionPolicy.canRefundFee(userId)) {
            throw new ForbiddenException("수수료 환불 권한이 없습니다. 권한 체계가 도입되기 전에는 사용할 수 없습니다.");
        }
        return close(userId, feeId, version, reason, List.of(CertificateFeeStatus.PAID),
                CertificateFeeStatus.REFUNDED, "CERT_FEE_REFUND", "수납 완료 상태의 수수료만 환불할 수 있습니다.", true);
    }

    @Transactional
    public int handleCertificateRevoked(String inttCd, Long certificateId) {
        LocalDateTime now = clock.now();
        CertificateFeeEntity before = feeRepository.findByCertificateForUpdate(inttCd, DOC_DIAGNOSIS, certificateId).orElse(null);
        int cancelled = feeRepository.cancelUnpaidByCertificate(inttCd, DOC_DIAGNOSIS, certificateId, null, now,
                "진단서 취소");
        if (cancelled > 0 && before != null) {
            auditSystem("CERT_FEE_AUTO_CANCEL", inttCd, before.getFeeId(), CertificateFeeStatus.UNPAID,
                    CertificateFeeStatus.CANCELLED, "진단서 취소", now);
        }
        int flagged = feeRepository.markRefundRequiredByCertificate(inttCd, DOC_DIAGNOSIS, certificateId, now,
                "진단서 취소");
        if (flagged > 0 && before != null) {
            auditSystem("CERT_FEE_AUTO_REFUND_REQUIRED", inttCd, before.getFeeId(), CertificateFeeStatus.PAID,
                    CertificateFeeStatus.PAID, "진단서 취소 환불 필요 표시", now);
        }
        return cancelled;
    }

    @Transactional
    public int reconcileRefundRequired(String inttCd) {
        LocalDateTime now = clock.now();
        int flagged = 0;
        for (Long feeId : feeRepository.findPaidUnflaggedForRevoked(inttCd, DOC_DIAGNOSIS,
                DiagnosisCertificateEntity.CertificateStatus.REVOKED)) {
            if (feeRepository.markRefundRequiredById(feeId, inttCd, now, "진단서 취소 대조") > 0) {
                flagged++;
                auditSystem("CERT_FEE_AUTO_REFUND_REQUIRED", inttCd, feeId, CertificateFeeStatus.PAID,
                        CertificateFeeStatus.PAID, "진단서 취소 대조 환불 필요 표시", now);
            }
        }
        return flagged;
    }

    @Transactional(readOnly = true)
    public org.springframework.data.domain.Page<CertificateFeeEntity> listRefundPending(int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return feeRepository.findByInttCdAndStatusAndRefundRequiredTrueOrderByFeeIdAsc(
                TenantContext.requireTenantId(), CertificateFeeStatus.PAID,
                org.springframework.data.domain.PageRequest.of(Math.max(page, 0), safeSize));
    }

    private CertificateFeeEntity close(Long userId, Long feeId, Long version, String reason,
                                       List<CertificateFeeStatus> from, CertificateFeeStatus to, String action,
                                       String invalidMessage, boolean publish) {
        String inttCd = TenantContext.requireTenantId();
        if (version == null) {
            throw new ValidationException("버전이 필요합니다.");
        }
        if (reason == null || reason.isBlank() || reason.length() > MAX_REASON) {
            throw new ValidationException("사유는 1자에서 200자여야 합니다.");
        }
        CertificateFeeEntity before = get(feeId);
        int updated = to == CertificateFeeStatus.CANCELLED
                ? feeRepository.cancelUnpaid(feeId, inttCd, version, userId, clock.now(), reason.strip())
                : feeRepository.close(feeId, inttCd, version, from, to, userId, clock.now(), reason.strip());
        if (updated == 0) {
            throw conflictOrInvalid(feeId, version, invalidMessage);
        }
        audit(userId, action, feeId, "reason=" + reason.strip());
        if (publish) {
            eventPublisher.publishEvent(new CertificateFeeClosedEvent(inttCd, before.getDocType(),
                    before.getCertificateId(), feeId, reason.strip()));
        }
        return get(feeId);
    }

    private RuntimeException conflictOrInvalid(Long feeId, Long version, String invalidMessage) {
        CertificateFeeEntity current = feeRepository.findByIdAndInttCd(feeId, TenantContext.requireTenantId())
                .orElse(null);
        if (current == null) {
            return new NotFoundException("수수료 청구를 찾을 수 없습니다.");
        }
        if (!current.getVersion().equals(version)) {
            return new DuplicateException("다른 사용자가 먼저 수정했습니다. 새로 고친 뒤 다시 시도해 주세요.");
        }
        return new BusinessException(invalidMessage);
    }

    private static String normalizeApproval(PaymentMethod method, String approvalNumber) {
        if (method == PaymentMethod.CASH) {
            return null;
        }
        if (approvalNumber == null || approvalNumber.isBlank() || approvalNumber.strip().length() > MAX_APPROVAL) {
            throw new ValidationException("현금 외 결제는 승인 번호가 필요합니다.");
        }
        return approvalNumber.strip();
    }

    private static void requireValidCertificate(DiagnosisCertificateEntity certificate) {
        if (certificate.getStatus() == DiagnosisCertificateEntity.CertificateStatus.REVOKED) {
            throw new BusinessException("취소된 진단서에는 수수료를 처리할 수 없습니다.");
        }
    }

    private void auditSystem(String action, String inttCd, Long feeId, CertificateFeeStatus from,
                             CertificateFeeStatus to, String reason, LocalDateTime at) {
        java.util.Map<String, Object> after = new java.util.LinkedHashMap<>();
        after.put("actor", "SYSTEM");
        after.put("inttCd", inttCd);
        after.put("feeId", feeId);
        after.put("from", from.name());
        after.put("to", to.name());
        after.put("reason", reason);
        after.put("at", at.toString());
        auditService.logAuditRequired(SYSTEM_USER_ID, action, AUDIT_ENTITY, String.valueOf(feeId), null, after,
                null, null);
    }

    private void audit(Long userId, String action, Long feeId, String detail) {
        auditService.logAuditRequired(userId, action, AUDIT_ENTITY, String.valueOf(feeId), null, detail, null, null);
    }

}
