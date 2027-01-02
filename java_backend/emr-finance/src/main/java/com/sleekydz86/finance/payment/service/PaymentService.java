package com.sleekydz86.finance.payment.service;

import com.sleekydz86.core.common.time.DayEnd;
import org.springframework.beans.factory.annotation.Autowired;
import com.sleekydz86.domain.common.tenant.TenantGuard;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.audit.annotation.AuditLog;
import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.event.publisher.EventPublisher;
import com.sleekydz86.core.lock.annotation.DistributedLock;
import com.sleekydz86.domain.common.page.RowChunks;
import com.sleekydz86.domain.common.page.StablePage;
import com.sleekydz86.domain.common.service.BaseService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.dto.PaymentCalculationResult;
import com.sleekydz86.finance.payment.dto.*;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.event.PaymentCancelledEvent;
import com.sleekydz86.finance.payment.event.PaymentCompletedEvent;
import com.sleekydz86.finance.payment.event.PaymentCreatedEvent;
import com.sleekydz86.finance.payment.event.PaymentRefundedEvent;
import com.sleekydz86.finance.payment.exception.PaymentAmountOutdatedException;
import com.sleekydz86.finance.payment.exception.PaymentCoverageUnknownException;
import com.sleekydz86.finance.payment.exception.PaymentRecalculatingException;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.type.PaymentStatus;
import com.sleekydz86.finance.type.PaymentMethod;
import com.sleekydz86.finance.payment.entity.PaymentTransactionEntity;
import com.sleekydz86.finance.payment.entity.PaymentTransactionType;
import com.sleekydz86.finance.payment.repository.PaymentTransactionRepository;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.concurrent.TimeUnit;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class PaymentService implements BaseService<PaymentEntity, Long> {

    private final PaymentRepository paymentRepository;
    private final TreatmentService treatmentService;
    private final PatientService patientService;
    private final PaymentCalculationService paymentCalculationService;
    private final PaymentValidationService paymentValidationService;
    private final EventPublisher eventPublisher;
    private final PaymentNotificationService paymentNotificationService;
    private final RedisTemplate<String, Object> redisTemplate;
    private final AuditService auditService;
    private final PaymentTransactionRepository transactionRepository;
    private final PaymentRecalculationIssueService recalculationIssueService;

    @Autowired(required = false)
    private List<PaymentChangeListener> changeListeners = List.of();

    private static final String CACHE_PREFIX_PAYMENT = "payment:";
    private static final String CACHE_PREFIX_PAYMENT_TREATMENT = "payment:treatment:";
    private static final long CACHE_TTL_HOURS = 1;
    private static final Pattern REFUND_KEY = Pattern.compile("[A-Za-z0-9._:-]{8,100}");

    @Transactional(isolation = Isolation.READ_COMMITTED)
    @AuditLog(action = AuditLog.ActionType.CREATE)
    @DistributedLock(
            key = "'payment_register:' + #request.treatmentId",
            waitTime = 3L,
            leaseTime = 10L
    )
    public PaymentResponse registerPayment(PaymentRegisterRequest request) {

        TreatmentEntity treatment = treatmentService.getTreatmentById(request.getTreatmentId());

        paymentValidationService.validateTreatmentStatus(treatment);

        if (paymentRepository.findByTreatmentEntity_TreatmentId(request.getTreatmentId()).isPresent()) {
            throw new DuplicateException("이미 결제 정보가 등록된 진료입니다.");
        }

        Long patientNo = treatmentService.findStoredPatientNo(treatment.getTreatmentId());
        if (patientNo == null) {
            throw new NotFoundException("환자 정보를 찾을 수 없습니다.");
        }
        PatientEntity patient = patientService.getPatientInInstitution(patientNo);

        Optional<PaymentCalculationService.Rates> basis = paymentCalculationService.tryVerifiedRates(patient).rates();
        paymentRepository.lockTreatment(treatment.getTreatmentId());
        FeeBreakdown fees = paymentCalculationService.currentFees(treatment.getTreatmentId());
        Optional<PaymentCalculationResult> decided = basis.filter(fees::isDecidedFor)
                .map(rates -> paymentCalculationService.calculate(fees, rates));

        PaymentEntity payment = PaymentEntity.builder()
                .treatmentEntity(treatment)
                .patientEntity(patient)
                .paymentStatus(PaymentStatus.UNPAID)
                .paymentTotalAmount(Money.of(fees.total()))
                .paymentSelfPay(decided.map(result -> Money.of(result.getSelfPay())).orElse(null))
                .paymentInsuranceMoney(decided.map(result -> Money.of(result.getInsuranceMoney())).orElse(null))
                .paymentCurrentMoney(Money.zero())
                .paymentAmount(Money.zero())
                .paymentRemainMoney(decided.map(result -> Money.of(result.getSelfPay())).orElse(null))
                .paymentMethod(request.getPaymentMethod())
                .paymentDate(LocalDateTime.now())
                .build();

        basis.ifPresent(rates -> payment.recordCalculationBasis(rates.selfPayRate(), rates.discountRate()));
        payment.markCoverageApplied();

        PaymentEntity saved;
        try {
            saved = paymentRepository.saveAndFlush(payment);
        } catch (org.springframework.dao.DataIntegrityViolationException exception) {
            throw new DuplicateException("이미 결제 정보가 등록된 진료입니다.", exception);
        }

        if (basis.isEmpty()) {
            recalculationIssueService.record(saved, com.sleekydz86.finance.payment.entity.RecalculationIssueReason.QUALIFICATION_FAILED);
        } else if (decided.isEmpty()) {
            recalculationIssueService.record(saved, com.sleekydz86.finance.payment.entity.RecalculationIssueReason.COVERAGE_UNKNOWN);
        }

        eventPublisher.publish(new PaymentCreatedEvent(
                saved.getPaymentId(),
                saved.getTreatmentEntity().getTreatmentId(),
                patient.getPatientNoValue()));

        return PaymentResponse.from(saved);
    }

    public Optional<PaymentResponse> findRegisteredPayment(Long treatmentId) {
        return paymentRepository.findByTreatmentIdAndInttCd(treatmentId, TenantContext.requireTenantId())
                .map(PaymentResponse::from);
    }

    public PaymentResponse getPaymentById(Long paymentId) {
        String cacheKey = tenantCachePrefix(CACHE_PREFIX_PAYMENT, TenantContext.requireTenantId()) + paymentId;
        PaymentResponse cached = readCachedPayment(cacheKey);
        if (cached != null) {
            return cached;
        }

        PaymentEntity payment = paymentRepository.findDetailByIdAndInttCd(paymentId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("결제를 찾을 수 없습니다. ID: " + paymentId));
        PaymentResponse response = PaymentResponse.from(payment);
        writeCachedPayment(cacheKey, response);
        return response;
    }

    @Transactional
    public PaymentDetailResponse readPaymentDetail(Long userId, Long paymentId, String reason) {
        PaymentDetailResponse response = getPaymentDetailById(paymentId);
        auditService.logRead(userId, "Payment", String.valueOf(paymentId), reason);
        return response;
    }

    @Transactional
    public PaymentResponse readPaymentByTreatmentId(Long userId, Long treatmentId, String reason) {
        PaymentResponse response = getPaymentByTreatmentId(treatmentId);
        auditService.logRead(userId, "Payment", "treatment:" + treatmentId, reason);
        return response;
    }

    @Transactional
    public Page<PaymentResponse> readPaymentsByPatientNo(Long userId, Long patientNo, Pageable pageable, String reason) {
        Page<PaymentResponse> payments = getPaymentsByPatientNo(patientNo, pageable);
        auditService.logRead(userId, "Payment", "patient:" + patientNo, reason);
        return payments;
    }

    @Transactional
    public Page<PaymentResponse> readPaymentsByStatus(Long userId, PaymentStatus status, Pageable pageable, String reason) {
        Page<PaymentResponse> payments = getPaymentsByStatus(status, pageable);
        auditService.logRead(userId, "Payment", "status:" + status, reason);
        return payments;
    }

    @Transactional
    public Page<PaymentResponse> readOpenPayments(Long userId, PaymentStatus status, boolean amountUndecided, Pageable pageable, String reason) {
        List<PaymentStatus> statuses = status != null ? List.of(status) : List.of(PaymentStatus.UNPAID, PaymentStatus.PARTIAL);
        Page<PaymentResponse> payments = withPatients(paymentRepository
                .findOpenByAmountUndecided(statuses, TenantContext.requireTenantId(), amountUndecided, stable(pageable)))
                .map(PaymentResponse::from);
        auditService.logRead(userId, "Payment", "status:" + statuses + " amount-undecided:" + amountUndecided, reason);
        return payments;
    }

    @Transactional
    public Page<PaymentResponse> readAllPayments(Long userId, Pageable pageable, String reason) {
        Page<PaymentResponse> payments = getAllPayments(pageable);
        auditService.logRead(userId, "Payment", "all", reason);
        return payments;
    }

    @Transactional
    public List<PaymentResponse> readPaymentsByDateRange(Long userId, LocalDate start, LocalDate end, String reason) {
        List<PaymentResponse> payments = getPaymentsByDateRange(start, end);
        auditService.logRead(userId, "Payment", "date-range:" + start + "~" + end, reason);
        return payments;
    }

    @Transactional
    public List<PaymentResponse> readTodayPayments(Long userId, String reason) {
        List<PaymentResponse> payments = getTodayPayments();
        auditService.logRead(userId, "Payment", "today", reason);
        return payments;
    }

    @Transactional
    public List<PaymentResponse> readUnpaidPaymentsByPatientNo(Long userId, Long patientNo, String reason) {
        List<PaymentResponse> payments = getUnpaidPaymentsByPatientNo(patientNo);
        auditService.logRead(userId, "Payment", "patient:" + patientNo + ":unpaid", reason);
        return payments;
    }

    @Transactional
    public PaymentCalculationResult readPaymentCalculation(Long userId, Long treatmentId, Long patientNo, String reason) {
        PaymentCalculationResult result = calculatePaymentAmount(treatmentId, patientNo);
        auditService.logRead(userId, "Payment", "calculate:treatment:" + treatmentId, reason);
        return result;
    }

    @Transactional
    public void exportPayments(Long userId, LocalDate startDate, LocalDate endDate, PaymentStatus status, String reason,
                               Consumer<PaymentExportRow> sink) {
        String institution = TenantContext.requireTenantId();
        String target;
        if (startDate != null && endDate != null) {
            LocalDateTime end = DayEnd.of(endDate);
            RowChunks.forEach(last -> paymentRepository.findExportRowsByPeriod(institution, status,
                    last == null ? startDate.atStartOfDay() : last.paymentDate(), end,
                    last == null ? 0L : last.paymentId(), Limit.of(RowChunks.SIZE)), sink);
            target = "export:date-range:" + startDate + "~" + endDate + (status != null ? ":status:" + status : "");
        } else {
            RowChunks.forEach(last -> paymentRepository.findExportRows(institution, status,
                    last == null ? 0L : last.paymentId(), Limit.of(RowChunks.SIZE)), sink);
            target = status != null ? "export:status:" + status : "export:all";
        }
        auditService.logRead(userId, "Payment", target, reason);
    }

    private Page<PaymentEntity> withPatients(Page<PaymentEntity> page) {
        withPatients(page.getContent());
        return page;
    }

    private List<PaymentEntity> withPatients(List<PaymentEntity> payments) {
        RowChunks.split(payments.stream().map(PaymentEntity::getPaymentId).toList(), paymentRepository::loadPatients);
        return payments;
    }

    private static Pageable stable(Pageable pageable) {
        return StablePage.of(pageable, PaymentEntity.class, "paymentId");
    }

    public PaymentDetailResponse getPaymentDetailById(Long paymentId) {
        PaymentEntity payment = paymentRepository.findDetailByIdAndInttCd(paymentId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("결제를 찾을 수 없습니다. ID: " + paymentId));
        return PaymentDetailResponse.from(payment);
    }

    public PaymentResponse getPaymentByTreatmentId(Long treatmentId) {
        String cacheKey = tenantCachePrefix(CACHE_PREFIX_PAYMENT_TREATMENT, TenantContext.requireTenantId()) + treatmentId;
        PaymentResponse cached = readCachedPayment(cacheKey);
        if (cached != null) {
            return cached;
        }

        PaymentEntity payment = paymentRepository.findByTreatmentIdAndInttCd(treatmentId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("해당 진료의 결제 정보를 찾을 수 없습니다. TreatmentId: " + treatmentId));
        PaymentResponse response = PaymentResponse.from(payment);
        writeCachedPayment(cacheKey, response);
        return response;
    }

    public Page<PaymentResponse> getPaymentsByPatientNo(Long patientNo, Pageable pageable) {
        patientService.getPatientInInstitution(patientNo);
        return withPatients(paymentRepository.findByPatientNoAndInttCd(patientNo, TenantContext.requireTenantId(), stable(pageable)))
                .map(PaymentResponse::from);
    }

    public Page<PaymentResponse> getPaymentsByStatus(PaymentStatus status, Pageable pageable) {
        Page<PaymentEntity> payments = withPatients(paymentRepository.findByStatusAndInttCd(status, TenantContext.requireTenantId(), stable(pageable)));
        return payments.map(PaymentResponse::from);
    }

    public List<PaymentResponse> getPaymentsByDateRange(LocalDate start, LocalDate end) {
        LocalDateTime startDateTime = start.atStartOfDay();
        LocalDateTime endDateTime = DayEnd.of(end);
        List<PaymentEntity> payments = withPatients(paymentRepository.findByPeriodAndInttCd(startDateTime, endDateTime, TenantContext.requireTenantId()));
        return payments.stream().map(PaymentResponse::from).collect(Collectors.toList());
    }

    public List<PaymentResponse> getTodayPayments() {
        List<PaymentEntity> payments = withPatients(paymentRepository.findByPeriodAndInttCd(LocalDate.now().atStartOfDay(), DayEnd.of(LocalDate.now()), TenantContext.requireTenantId()));
        return payments.stream().map(PaymentResponse::from).collect(Collectors.toList());
    }

    public List<PaymentResponse> getUnpaidPaymentsByPatientNo(Long patientNo) {
        patientService.getPatientInInstitution(patientNo);
        List<PaymentEntity> payments = paymentRepository.findByPatientNoAndInttCd(patientNo, TenantContext.requireTenantId());
        return payments.stream()
                .filter(p -> p.getPaymentStatus() == PaymentStatus.UNPAID ||
                        p.getPaymentStatus() == PaymentStatus.PARTIAL)
                .map(PaymentResponse::from)
                .collect(Collectors.toList());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    @AuditLog(action = AuditLog.ActionType.UPDATE)
    @DistributedLock(
            key = "'payment_update:' + #paymentId",
            waitTime = 3L,
            leaseTime = 10L
    )
    public PaymentResponse updatePayment(Long paymentId, PaymentUpdateRequest request) {
        lockTreatmentOf(paymentId);
        PaymentEntity payment = getPaymentForStatusChange(paymentId);

        paymentValidationService.validateNotPaid(payment);
        requireCurrentAmount(paymentId);
        requireDecidedCoverage(payment);
        paymentValidationService.validateConfirmedAmount(payment, request.getConfirmedSelfPay(), request.getConfirmedRemainMoney());

        paymentValidationService.validatePaymentAmount(request.getPaymentAmount(),
                payment.getPaymentTotalAmountValue());
        paymentValidationService.validatePartialAmount(payment, request.getPaymentAmount());

        keepEarlierHistory(payment);
        payment.partialPay(Money.of(request.getPaymentAmount()));
        boolean firstCompletion = payment.getPaymentStatus() == PaymentStatus.PAID && payment.markCompletionNotified();
        if (request.getPaymentMethod() != null) {
            payment.updatePaymentMethod(request.getPaymentMethod());
        }

        PaymentEntity saved = paymentRepository.save(payment);
        recordTransaction(saved, PaymentTransactionType.COLLECT, request.getPaymentAmount(),
                saved.getPaymentMethod(), null, null);
        PaymentResponse response = PaymentResponse.from(saved);
        if (firstCompletion) {
            paymentNotificationService.sendPaymentCompletedNotification(saved);
        }
        runAfterCommit(() -> {
            invalidatePaymentCache(saved);
            if (firstCompletion) {
                eventPublisher.publish(new PaymentCompletedEvent(
                        saved.getPaymentId(),
                        saved.getTreatmentEntity().getTreatmentId(),
                        saved.getPatientEntity() != null ? saved.getPatientEntity().getPatientNoValue() : null));
            }
        });

        return response;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    @AuditLog(action = AuditLog.ActionType.UPDATE)
    @DistributedLock(
            key = "'payment_complete:' + #paymentId",
            waitTime = 3L,
            leaseTime = 10L
    )
    public PaymentResponse completePayment(Long paymentId, PaymentCompleteRequest request) {
        String institution = TenantContext.requireTenantId();
        lockTreatmentOf(paymentId);
        PaymentEntity before = paymentRepository.findByIdAndInttCdForUpdate(paymentId, institution).orElse(null);
        if (before != null) {
            requireCurrentAmount(paymentId);
            requireDecidedCoverage(before);
            paymentValidationService.validateConfirmedAmount(before, request.getConfirmedSelfPay(), request.getConfirmedRemainMoney());
        }
        Long receivedBefore = before != null ? before.getPaymentCurrentMoneyValue() : null;
        boolean notifiedBefore = before != null && before.getCompletionNotifiedAt() != null;
        if (before != null && before.getPaymentStatus() != PaymentStatus.PAID) {
            keepEarlierHistory(before);
        }
        int updated = paymentRepository.markPaidIfOpen(
                paymentId,
                PaymentStatus.PAID,
                request.getPaymentMethod(),
                request.getApprovalNumber(),
                request.getCardCompany(),
                LocalDateTime.now(),
                List.of(PaymentStatus.UNPAID, PaymentStatus.PARTIAL),
                institution,
                request.getConfirmedSelfPay(),
                request.getConfirmedRemainMoney());

        PaymentEntity saved = paymentRepository.findDetailByIdAndInttCd(paymentId, institution)
                .orElseThrow(() -> new NotFoundException("결제를 찾을 수 없습니다. ID: " + paymentId));

        if (updated == 0) {
            if (saved.getPaymentStatus() == PaymentStatus.PAID) {
                return PaymentResponse.from(saved, true);
            }
            paymentValidationService.validateConfirmedAmount(saved, request.getConfirmedSelfPay(), request.getConfirmedRemainMoney());
            throw new BusinessException("취소되거나 환불된 결제는 완료할 수 없습니다.");
        }

        long collected = (saved.getPaymentCurrentMoneyValue() != null ? saved.getPaymentCurrentMoneyValue() : 0L)
                - (receivedBefore != null ? receivedBefore : 0L);
        if (collected > 0) {
            recordTransaction(saved, PaymentTransactionType.COLLECT, collected,
                    request.getPaymentMethod(), request.getApprovalNumber(), null);
        }

        if (!notifiedBefore) {
            eventPublisher.publish(new PaymentCompletedEvent(
                    saved.getPaymentId(),
                    saved.getTreatmentEntity().getTreatmentId(),
                    saved.getPatientEntity() != null ? saved.getPatientEntity().getPatientNoValue() : null));
            paymentNotificationService.sendPaymentCompletedNotification(saved);
        }
        runAfterCommit(() -> invalidatePaymentCache(saved));

        return PaymentResponse.from(saved, false);
    }

    @Transactional
    @AuditLog(action = AuditLog.ActionType.DELETE)
    public PaymentResponse cancelPayment(Long paymentId, PaymentCancelRequest request) {
        PaymentEntity payment = TenantGuard.requireOwned(
                validateExists(paymentRepository, paymentId, "결제를 찾을 수 없습니다. ID: " + paymentId),
                "결제를 찾을 수 없습니다. ID: " + paymentId);

        if (payment.getPaymentStatus() != PaymentStatus.UNPAID) {
            throw new BusinessException("미수납 건만 취소할 수 있습니다.");
        }

        if (request.getCancelReason() == null || request.getCancelReason().isBlank()) {
            throw new IllegalArgumentException("취소 사유는 필수입니다.");
        }

        int updated = paymentRepository.markCancelledIfUnpaid(
                paymentId,
                PaymentStatus.CANCELLED,
                request.getCancelReason(),
                PaymentStatus.UNPAID);
        if (updated == 0) {
            throw new BusinessException("미수납 건만 취소할 수 있습니다.");
        }

        PaymentEntity saved = paymentRepository.findDetailByIdAndInttCd(paymentId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("결제를 찾을 수 없습니다. ID: " + paymentId));

        changeListeners.forEach(listener -> listener.cancelledOrRefunded(currentUserId(), paymentId, "수납 취소. " + request.getCancelReason()));
        eventPublisher.publish(new PaymentCancelledEvent(
                saved.getPaymentId(),
                saved.getTreatmentEntity().getTreatmentId(),
                request.getCancelReason()));

        runAfterCommit(() -> invalidatePaymentCache(saved));

        return PaymentResponse.from(saved);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    @AuditLog(action = AuditLog.ActionType.UPDATE)
    public PaymentResponse refundPayment(Long paymentId, PaymentRefundRequest request, String requestKey) {
        if (requestKey == null || !REFUND_KEY.matcher(requestKey).matches()) {
            throw new ValidationException("환불 요청 번호가 없거나 형식이 올바르지 않습니다.");
        }
        lockTreatmentOf(paymentId);
        PaymentEntity payment = getPaymentForStatusChange(paymentId);

        PaymentTransactionEntity previous = transactionRepository
                .findByPaymentIdAndRequestKey(paymentId, requestKey)
                .orElse(null);
        if (previous != null) {
            if (!previous.getAmount().equals(request.getRefundAmount())
                    || previous.getMethod() != request.getRefundMethod()) {
                throw new DuplicateException("같은 요청 번호로 다른 내용의 환불을 보냈습니다.");
            }
            return PaymentResponse.from(payment, true);
        }

        recalculationIssueService.findUnfinishedRecalculation(paymentId).ifPresent(reason -> {
            throw new PaymentRecalculatingException(reason);
        });
        if (payment.isAmountCheckRequired()) {
            throw new BusinessException("받은 금액 확인이 필요한 수납이라 환불할 수 없습니다. 실제 결제 내역을 확인해 주세요.");
        }
        long refundable = payment.getRefundableAmount();
        if (refundable <= 0) {
            throw new BusinessException("환불할 수 있는 금액이 없습니다.");
        }
        paymentValidationService.validateRefundAmount(request.getRefundAmount(), refundable);

        keepEarlierHistory(payment);
        payment.refund(Money.of(request.getRefundAmount()), request.getRefundMethod());

        PaymentEntity saved = paymentRepository.save(payment);
        recordTransaction(saved, PaymentTransactionType.REFUND, request.getRefundAmount(),
                request.getRefundMethod(), null, requestKey);

        changeListeners.forEach(listener -> listener.cancelledOrRefunded(currentUserId(), paymentId, "환불로 금액이 바뀜"));

        eventPublisher.publish(new PaymentRefundedEvent(
                saved.getPaymentId(),
                saved.getTreatmentEntity().getTreatmentId(),
                request.getRefundAmount()));

        runAfterCommit(() -> invalidatePaymentCache(saved));

        return PaymentResponse.from(saved);
    }

    public void afterRecalculation(PaymentEntity payment, boolean completed) {
        Long patientNo = payment.getPatientEntity() != null ? payment.getPatientEntity().getPatientNoValue() : null;
        Long treatmentId = payment.getTreatmentEntity().getTreatmentId();
        runAfterCommit(() -> invalidatePaymentCache(payment));
        if (completed) {
            eventPublisher.publish(new PaymentCompletedEvent(payment.getPaymentId(), treatmentId, patientNo));
            paymentNotificationService.sendPaymentCompletedNotification(payment);
        }
    }

    private void recordTransaction(PaymentEntity payment, PaymentTransactionType type, Long amount,
                                   PaymentMethod method, String approvalNumber, String requestKey) {
        transactionRepository.save(PaymentTransactionEntity.builder()
                .institutionCode(payment.getInttCd())
                .paymentId(payment.getPaymentId())
                .type(type)
                .amount(amount)
                .method(method)
                .approvalNumber(approvalNumber)
                .requestKey(requestKey)
                .actorId(currentUserId())
                .build());
    }

    private void keepEarlierHistory(PaymentEntity payment) {
        if (transactionRepository.existsByPaymentId(payment.getPaymentId())) {
            return;
        }
        long refunded = payment.getRefundAmountValue() != null ? payment.getRefundAmountValue() : 0L;
        long received = payment.getPaymentCurrentMoneyValue() != null ? payment.getPaymentCurrentMoneyValue() : 0L;
        if (received + refunded > 0) {
            transactionRepository.save(PaymentTransactionEntity.builder()
                    .institutionCode(payment.getInttCd())
                    .paymentId(payment.getPaymentId())
                    .type(PaymentTransactionType.COLLECT)
                    .amount(received + refunded)
                    .method(payment.getPaymentMethod())
                    .approvalNumber(payment.getApprovalNumber())
                    .occurredAt(payment.getApprovalDate() != null ? payment.getApprovalDate() : payment.getPaymentDate())
                    .build());
        }
        if (refunded > 0) {
            transactionRepository.save(PaymentTransactionEntity.builder()
                    .institutionCode(payment.getInttCd())
                    .paymentId(payment.getPaymentId())
                    .type(PaymentTransactionType.REFUND)
                    .amount(refunded)
                    .method(payment.getRefundMethod())
                    .occurredAt(payment.getRefundDate())
                    .build());
        }
    }

    public static Long currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication.getPrincipal() == null) {
            return null;
        }
        String principal = authentication.getPrincipal().toString();
        return principal.matches("[0-9]+") ? Long.valueOf(principal) : null;
    }

    private void runAfterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    action.run();
                } catch (RuntimeException exception) {
                    log.warn("커밋 뒤 후속 처리에 실패했습니다", exception);
                }
            }
        });
    }

    private void lockTreatmentOf(Long paymentId) {
        paymentRepository.findTreatmentId(paymentId, TenantContext.requireTenantId()).ifPresent(paymentRepository::lockTreatment);
    }

    private void requireCurrentAmount(Long paymentId) {
        if (recalculationIssueService.isAmountOutdated(paymentId)) {
            throw new PaymentAmountOutdatedException();
        }
    }

    private void requireDecidedCoverage(PaymentEntity payment) {
        if (payment.isAmountUndecided() && recalculationIssueService.isWaitingForCoverage(payment.getPaymentId())) {
            throw new PaymentCoverageUnknownException();
        }
    }

    private PaymentEntity getPaymentForStatusChange(Long paymentId) {
        return paymentRepository.findByIdAndInttCdForUpdate(paymentId, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("결제를 찾을 수 없습니다. ID: " + paymentId));
    }

    public Page<PaymentResponse> getAllPayments(Pageable pageable) {
        Page<PaymentEntity> payments = withPatients(paymentRepository.findByInttCd(TenantContext.requireTenantId(), stable(pageable)));
        return payments.map(PaymentResponse::from);
    }

    public PaymentCalculationResult calculatePaymentAmount(
            Long treatmentId, Long patientNo) {
        TreatmentEntity treatment = treatmentService.getTreatmentById(treatmentId);
        PatientEntity patient = patientService.getPatientInInstitution(patientNo);
        return paymentCalculationService.calculatePaymentAmount(treatment, patient);
    }

    private PaymentResponse readCachedPayment(String cacheKey) {
        try {
            Object cached = redisTemplate.opsForValue().get(cacheKey);
            if (cached instanceof PaymentResponse paymentResponse) {
                return paymentResponse;
            }
        } catch (RuntimeException exception) {
            log.warn("수납 캐시 조회에 실패했습니다", exception);
        }
        return null;
    }

    private void writeCachedPayment(String cacheKey, PaymentResponse response) {
        try {
            redisTemplate.opsForValue().set(cacheKey, response, CACHE_TTL_HOURS, TimeUnit.HOURS);
        } catch (RuntimeException exception) {
            log.warn("수납 캐시 저장에 실패했습니다", exception);
        }
    }

    private static String tenantCachePrefix(String prefix, String institution) {
        return prefix + (institution == null ? "none" : institution) + ":";
    }

    private void invalidatePaymentCache(PaymentEntity payment) {
        try {

            String institution = payment.getInttCd() != null ? payment.getInttCd() : TenantContext.getTenantId();
            redisTemplate.delete(tenantCachePrefix(CACHE_PREFIX_PAYMENT, institution) + payment.getPaymentId());

            if (payment.getTreatmentEntity() != null) {
                redisTemplate.delete(tenantCachePrefix(CACHE_PREFIX_PAYMENT_TREATMENT, institution) + payment.getTreatmentEntity().getTreatmentId());
            }

            log.debug("결제 캐시 무효화 완료: PaymentId={}", payment.getPaymentId());
        } catch (Exception e) {
            log.warn("결제 캐시 무효화 실패: PaymentId={}", payment.getPaymentId(), e);
        }
    }
}
