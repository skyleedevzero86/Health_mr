package com.sleekydz86.app.flow;

import com.sleekydz86.core.lock.service.DistributedLockService;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCompleteRequest;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeRequest;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeUpdateRequest;
import com.sleekydz86.finance.medicalfee.service.MedicalFeeService;
import com.sleekydz86.finance.payment.controller.PaymentController;
import com.sleekydz86.finance.payment.dto.PaymentCompleteRequest;
import com.sleekydz86.finance.payment.dto.PaymentRegisterRequest;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.permission.grant.FinancePermissionService;
import com.sleekydz86.finance.qualification.dto.AllQualificationsResponse;
import com.sleekydz86.finance.qualification.dto.HealthInsuranceResponse;
import com.sleekydz86.finance.qualification.service.QualificationService;
import com.sleekydz86.finance.type.PaymentMethod;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Mono;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

abstract class FeePaymentMySqlTestSupport extends ConsistencyMySqlTestSupport {

    private static int typeSequence = 1;

    @Autowired
    MedicalFeeService medicalFeeService;
    @Autowired
    PaymentService paymentService;
    @Autowired
    PaymentController paymentController;
    @Autowired
    @Qualifier("eventTaskExecutor")
    private Executor eventTaskExecutor;
    @MockitoBean
    JavaMailSenderImpl mailSender;
    @MockitoBean
    QualificationService qualificationService;
    @MockitoBean
    private DistributedLockService distributedLockService;
    @MockitoBean
    private FinancePermissionService financePermissionService;

    record Bill(Long treatmentId, Long feeId, Long paymentId) {
    }

    @BeforeEach
    void insuredPatientsWithoutLockServer() {
        when(qualificationService.getVerifiedQualifications(anyLong())).thenReturn(Mono.just(insured()));
        when(distributedLockService.tryLock(anyString(), anyLong(), anyLong()))
                .thenThrow(new DataAccessResourceFailureException("잠금 서버에 닿지 않음"));
    }

    static AllQualificationsResponse insured() {
        AllQualificationsResponse found = new AllQualificationsResponse();
        found.setHealthInsurance(new HealthInsuranceResponse(true, "일반", null, null));
        return found;
    }

    Bill bill(long fee) {
        Long treatmentId = finishedTreatment();
        Long feeId = addFee(treatmentId, fee);
        return new Bill(treatmentId, feeId, registerPayment(treatmentId));
    }

    Long finishedTreatment() {
        Long treatmentId = treatment(patient());
        treatmentService.startTreatment(treatmentId);
        TreatmentCompleteRequest request = new TreatmentCompleteRequest();
        request.setRevisionNo(0);
        treatmentService.completeTreatment(doctor(), treatmentId, request);
        until(() -> jdbc.queryForObject("SELECT COUNT(*) FROM payment WHERE treatment_id = ?", Long.class, treatmentId) == 1);
        jdbc.update("DELETE FROM payment_recalculation_issue WHERE treatment_id = ?", treatmentId);
        jdbc.update("DELETE FROM payment WHERE treatment_id = ?", treatmentId);
        return treatmentId;
    }

    Long registerPayment(Long treatmentId) {
        PaymentRegisterRequest request = new PaymentRegisterRequest();
        request.setTreatmentId(treatmentId);
        request.setPaymentMethod(PaymentMethod.CASH);
        return paymentService.registerPayment(request).getPaymentId();
    }

    Long addFee(Long treatmentId, long fee) {
        return addFee(treatmentId, fee, "COVERED");
    }

    Long addFee(Long treatmentId, long fee, String coverage) {
        String code = "PAY-" + typeSequence++;
        jdbc.update("INSERT INTO medical_type (is_active, medical_type_code, medical_type_fee, medical_type_name, coverage_kind) VALUES (1, ?, ?, ?, ?)",
                code, fee, "처치 " + code, coverage);
        Long typeId = jdbc.queryForObject("SELECT medical_type_id FROM medical_type WHERE medical_type_code = ?", Long.class, code);
        return medicalFeeService.createMedicalFee(new MedicalFeeRequest(typeId, 1), treatmentId).getMedicalFeeId();
    }

    Long type(long fee, String coverage) {
        String code = "TYPE-" + typeSequence++;
        jdbc.update("INSERT INTO medical_type (is_active, medical_type_code, medical_type_fee, medical_type_name, coverage_kind) VALUES (1, ?, ?, ?, ?)",
                code, fee, "처치 " + code, coverage);
        return jdbc.queryForObject("SELECT medical_type_id FROM medical_type WHERE medical_type_code = ?", Long.class, code);
    }

    void asStaff(Long userId, Runnable work) {
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(userId, null, java.util.List.of()));
        try {
            work.run();
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    void changeFee(Long feeId, long amount) {
        asStaff(doctor(), () -> medicalFeeService.updateMedicalFee(feeId, new MedicalFeeUpdateRequest(null, null, amount, "단가를 바로잡음")));
    }

    void removeFee(Long feeId) {
        asStaff(doctor(), () -> medicalFeeService.deleteMedicalFee(feeId, "잘못 등록함"));
    }

    void withoutBackgroundWorkers(Runnable work) {
        ThreadPoolTaskExecutor pool = (ThreadPoolTaskExecutor) eventTaskExecutor;
        until(() -> pool.getActiveCount() == 0 && pool.getThreadPoolExecutor().getQueue().isEmpty());
        CountDownLatch release = new CountDownLatch(1);
        Runnable busy = () -> {
            try {
                release.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        };
        try {
            until(() -> {
                try {
                    pool.execute(busy);
                } catch (TaskRejectedException full) {
                    return pool.getActiveCount() == pool.getMaxPoolSize() && pool.getThreadPoolExecutor().getQueue().remainingCapacity() == 0;
                }
                return false;
            });
            work.run();
        } finally {
            release.countDown();
            until(() -> pool.getActiveCount() == 0 && pool.getThreadPoolExecutor().getQueue().isEmpty());
        }
    }

    void complete(Long paymentId, long selfPay, long remain) {
        paymentController.completePayment(paymentId, new PaymentCompleteRequest(PaymentMethod.CASH, null, null, selfPay, remain), doctor());
    }

    String payment(Long paymentId) {
        return jdbc.queryForObject("SELECT CONCAT_WS(':', payment_status, payment_total_amount, payment_self_pay, payment_current_money, payment_remain_money) "
                + "FROM payment WHERE payment_id = ?", String.class, paymentId);
    }

    Long collected(Long paymentId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM payment_transaction WHERE payment_id = ? AND transaction_type = 'COLLECT'", Long.class, paymentId);
    }

    static void until(BooleanSupplier done) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!done.getAsBoolean() && System.nanoTime() < end) {
            try {
                Thread.sleep(5);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(stopped);
            }
        }
        assertThat(done.getAsBoolean()).as("20초 안에 끝나야 한다").isTrue();
    }
}
