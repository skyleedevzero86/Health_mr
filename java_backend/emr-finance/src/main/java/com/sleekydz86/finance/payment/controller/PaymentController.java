package com.sleekydz86.finance.payment.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.file.excel.export.ExcelExportService;
import com.sleekydz86.core.security.jwt.CustomErrorResponse;
import com.sleekydz86.finance.payment.dto.DailyPaymentStatistics;
import com.sleekydz86.finance.payment.dto.OpenPaymentCounts;
import com.sleekydz86.finance.payment.dto.PaymentCalculationResult;
import com.sleekydz86.finance.payment.dto.PaymentCancelRequest;
import com.sleekydz86.finance.payment.dto.PaymentCompleteRequest;
import com.sleekydz86.finance.payment.dto.PaymentDetailResponse;
import com.sleekydz86.finance.payment.dto.PaymentRefundRequest;
import com.sleekydz86.finance.payment.dto.PaymentRegisterRequest;
import com.sleekydz86.finance.payment.dto.PaymentResponse;
import com.sleekydz86.finance.payment.dto.PaymentUpdateRequest;
import com.sleekydz86.finance.payment.dto.PeriodPaymentStatistics;
import com.sleekydz86.finance.payment.dto.UnpaidPaymentStatistics;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.exception.PaymentAmountCheckException;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.service.PaymentRegistrationService;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.payment.service.PaymentBasisGate;
import com.sleekydz86.finance.permission.grant.FinancePermission;
import com.sleekydz86.finance.permission.grant.FinancePermissionService;
import com.sleekydz86.finance.payment.service.PaymentStatisticsService;
import com.sleekydz86.finance.type.PaymentStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "수납")
@RestController
@RequestMapping("/api/payment")
@RequiredArgsConstructor
public class PaymentController {

    private static final String AMOUNT_CHECK_RULE = "직원이 화면에서 확인한 본인부담금을 confirmedSelfPay 에 미수 잔액을 confirmedRemainMoney 에 담는다. "
            + "수납 직전의 금액과 둘 다 같아야 돈을 받는다. 보내지 않거나 하나라도 다르면 받은 기록을 남기지 않고 409 와 오류 코드 "
            + PaymentAmountCheckException.CODE + " 로 답하며 details 에 지금 금액을 담는다. 직원이 새 금액을 확인한 뒤 그 금액으로 다시 요청해야 한다. "
            + "자격을 확인하지 못해 금액이 비어 있던 수납은 자격을 먼저 다시 확인한다. 조회가 실패하면 400 으로 막고 잠시 뒤 다시 시도하라고 답한다. "
            + "자격은 있는데 종류가 비어 있거나 지원하지 않는 값이면 400 으로 막고 막힌 까닭과 직원이 확인할 항목을 답한다. 이때는 다시 시도해도 풀리지 않는다. "
            + "확인되면 금액만 정한 뒤 409 로 새 금액을 알린다";

    private static final String UNDECIDED_RULE = "본인 부담금이 정해지지 않은 수납은 미수납과 일부 수납 건수에 넣지 않고 amountUndecidedCount 로 따로 센다";

    private final PaymentService paymentService;
    private final PaymentStatisticsService paymentStatisticsService;
    private final ExcelExportService excelExportService;
    private final PaymentRepository paymentRepository;
    private final PaymentRegistrationService paymentRegistrationService;
    private final FinancePermissionService financePermissionService;
    private final PaymentBasisGate paymentBasisGate;

    @Operation(summary = "수납 등록",
            description = "같은 요청이 두 번 처리되지 않게 X-Idempotency-Key 를 보낼 수 있다. 자격이나 금액을 정하는 자격의 종류를 확인하지 못하면 본인 부담금과 보험 부담금과 남은 금액을 비워 두고 등록하며 확인될 때까지 수납할 수 없다")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping("/register")
    @AuthRole(value = { "STAFF", "ADMIN" }, permissions = {"PAYMENT_VIEW", "PAYMENT_REGISTER"})
    public ResponseEntity<Map<String, Object>> registerPayment(
            @Valid @RequestBody PaymentRegisterRequest request,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String requestKey,
            @AuthUser Long userId) {
        PaymentResponse response = paymentRegistrationService.register(userId, requestKey, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "결제 등록이 완료되었습니다.",
                "data", response));
    }

    @Operation(summary = "수납 상세 조회",
            description = "본인 부담금과 보험 부담금과 남은 금액이 비어 있으면 자격을 아직 확인하지 못한 수납이다")
    @GetMapping("/{paymentId}")
    @AuthRole(value = { "STAFF", "ADMIN", "DOCTOR" }, permissions = {"PAYMENT_VIEW"})
    public ResponseEntity<Map<String, Object>> getPayment(
            @AuthUser Long userId,
            @PathVariable Long paymentId,
            @RequestParam(value = "reason", required = false) String reason) {
        PaymentDetailResponse response = paymentService.readPaymentDetail(userId, paymentId, reason);
        return ResponseEntity.ok(Map.of(
                "message", "결제 상세 정보를 조회했습니다.",
                "data", response));
    }

    @Operation(summary = "수납 목록 조회",
            description = "본인 부담금과 보험 부담금과 남은 금액이 비어 있으면 자격을 아직 확인하지 못한 수납이다. "
                    + "amountUndecided 에 true 를 보내면 받을 돈이 남은 수납 가운데 본인 부담금이 정해지지 않은 것만 주고 false 를 보내면 정해진 것만 준다. "
                    + "보내지 않거나 상태가 미수납과 일부 수납이 아니거나 환자번호를 보내면 이 조건을 쓰지 않는다")
    @GetMapping
    @AuthRole(value = { "STAFF", "ADMIN" }, permissions = {"PAYMENT_VIEW"})
    public ResponseEntity<Page<PaymentResponse>> getAllPayments(
            @AuthUser Long userId,
            @RequestParam(value = "reason", required = false) String reason,
            @RequestParam(required = false) Long patientNo,
            @RequestParam(required = false) PaymentStatus status,
            @Parameter(description = "본인 부담금이 정해지지 않은 수납만 볼지. false 는 정해진 수납만")
            @RequestParam(required = false) Boolean amountUndecided,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            Pageable pageable) {

        Page<PaymentResponse> payments;
        boolean open = status == null || status == PaymentStatus.UNPAID || status == PaymentStatus.PARTIAL;
        if (patientNo != null) {
            payments = paymentService.readPaymentsByPatientNo(userId, patientNo, pageable, reason);
        } else if (amountUndecided != null && open) {
            payments = paymentService.readOpenPayments(userId, status, amountUndecided, pageable, reason);
        } else if (status != null) {
            payments = paymentService.readPaymentsByStatus(userId, status, pageable, reason);
        } else {
            payments = paymentService.readAllPayments(userId, pageable, reason);
        }

        return ResponseEntity.ok(payments);
    }

    @Operation(summary = "받을 돈이 남은 수납 건수 조회",
            description = "미수납과 일부 수납과 금액 미확정 건수를 한 번에 세어 준다. 한 수납은 셋 가운데 한 곳에만 들어간다")
    @GetMapping("/counts")
    @AuthRole(value = { "STAFF", "ADMIN" }, permissions = {"PAYMENT_VIEW"})
    public ResponseEntity<OpenPaymentCounts> getOpenPaymentCounts() {
        return ResponseEntity.ok(paymentStatisticsService.getOpenPaymentCounts());
    }

    @Operation(summary = "진료의 수납 조회")
    @GetMapping("/treatment/{treatmentId}")
    @AuthRole(value = { "STAFF", "ADMIN", "DOCTOR" }, permissions = {"PAYMENT_VIEW"})
    public ResponseEntity<Map<String, Object>> getPaymentByTreatmentId(
            @AuthUser Long userId,
            @PathVariable Long treatmentId,
            @RequestParam(value = "reason", required = false) String reason) {
        PaymentResponse response = paymentService.readPaymentByTreatmentId(userId, treatmentId, reason);
        return ResponseEntity.ok(Map.of(
                "message", "진료 결제 정보를 조회했습니다.",
                "data", response));
    }

    @Operation(summary = "환자의 수납 목록 조회")
    @GetMapping("/patient/{patientNo}")
    @AuthRole(value = { "STAFF", "ADMIN", "DOCTOR" }, permissions = {"PAYMENT_VIEW"})
    public ResponseEntity<Page<PaymentResponse>> getPaymentsByPatientNo(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        return ResponseEntity.ok(paymentService.readPaymentsByPatientNo(userId, patientNo, pageable, reason));
    }

    @Operation(summary = "상태별 수납 목록 조회",
            description = "저장된 상태 그대로 찾아 본인 부담금이 정해지지 않은 수납도 미수납에 들어간다. 건수는 받을 돈이 남은 수납 건수 조회를 쓴다")
    @GetMapping("/status/{status}")
    @AuthRole(value = { "STAFF", "ADMIN" }, permissions = {"PAYMENT_VIEW"})
    public ResponseEntity<Page<PaymentResponse>> getPaymentsByStatus(
            @AuthUser Long userId,
            @PathVariable PaymentStatus status,
            Pageable pageable,
            @RequestParam(value = "reason", required = false) String reason) {
        return ResponseEntity.ok(paymentService.readPaymentsByStatus(userId, status, pageable, reason));
    }

    @Operation(summary = "기간별 수납 조회")
    @GetMapping("/date-range")
    @AuthRole(value = { "STAFF", "ADMIN" }, permissions = {"PAYMENT_VIEW"})
    public ResponseEntity<Map<String, Object>> getPaymentsByDateRange(
            @AuthUser Long userId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end,
            @RequestParam(value = "reason", required = false) String reason) {
        List<PaymentResponse> payments = paymentService.readPaymentsByDateRange(userId, start, end, reason);
        return ResponseEntity.ok(Map.of(
                "message", "기간별 결제 목록을 조회했습니다.",
                "data", payments));
    }

    @Operation(summary = "오늘 수납 조회")
    @GetMapping("/today")
    @AuthRole(value = { "STAFF", "ADMIN" }, permissions = {"PAYMENT_VIEW"})
    public ResponseEntity<Map<String, Object>> getTodayPayments(
            @AuthUser Long userId,
            @RequestParam(value = "reason", required = false) String reason) {
        List<PaymentResponse> payments = paymentService.readTodayPayments(userId, reason);
        return ResponseEntity.ok(Map.of(
                "message", "오늘 결제 목록을 조회했습니다.",
                "data", payments));
    }

    @Operation(summary = "환자의 미납 조회",
            description = "받을 돈이 남은 수납을 모두 준다. 본인 부담금과 남은 금액이 비어 있으면 금액이 정해지지 않은 수납이다")
    @GetMapping("/patient/{patientNo}/unpaid")
    @AuthRole(value = { "STAFF", "ADMIN", "DOCTOR" }, permissions = {"PAYMENT_VIEW"})
    public ResponseEntity<Map<String, Object>> getUnpaidPaymentsByPatientNo(
            @AuthUser Long userId,
            @PathVariable Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        List<PaymentResponse> payments = paymentService.readUnpaidPaymentsByPatientNo(userId, patientNo, reason);
        return ResponseEntity.ok(Map.of(
                "message", "미수 결제 목록을 조회했습니다.",
                "data", payments));
    }

    @Operation(summary = "수납 입력",
            description = "이번에 받을 금액과 결제 수단을 적는다. 이번에 받을 금액은 0원보다 크고 미수 잔액보다 작아야 한다. 원무도 CASH_COLLECT 권한이 있어야 한다. 시스템 관리자는 없어도 된다. "
                    + AMOUNT_CHECK_RULE)
    @PutMapping("/{paymentId}")
    @AuthRole(value = { "STAFF", "ADMIN" }, permissions = {"PAYMENT_VIEW", "CASH_COLLECT"})
    public ResponseEntity<Map<String, Object>> updatePayment(
            @PathVariable Long paymentId,
            @Valid @RequestBody PaymentUpdateRequest request,
            @AuthUser Long userId) {
        financePermissionService.require(userId, FinancePermission.CASH_COLLECT);
        paymentBasisGate.requireDecidedBasis(paymentId);
        PaymentResponse response = paymentService.updatePayment(paymentId, request);
        return ResponseEntity.ok(Map.of(
                "message", "결제 정보를 수정했습니다.",
                "data", response));
    }

    @Operation(summary = "수납 완료",
            description = "원무도 PAYMENT_COMPLETE 권한이 있어야 한다. 시스템 관리자는 없어도 된다. " + AMOUNT_CHECK_RULE)
    @PostMapping("/{paymentId}/complete")
    @AuthRole(value = { "STAFF", "ADMIN" }, permissions = {"PAYMENT_VIEW", "PAYMENT_COMPLETE"})
    public ResponseEntity<Map<String, Object>> completePayment(
            @PathVariable Long paymentId,
            @Valid @RequestBody PaymentCompleteRequest request,
            @AuthUser Long userId) {
        financePermissionService.require(userId, FinancePermission.PAYMENT_COMPLETE);
        paymentBasisGate.requireDecidedBasis(paymentId);
        PaymentResponse response = paymentService.completePayment(paymentId, request);
        String message = response.isAlreadyProcessed() ? "이미 처리된 수납입니다." : "결제 완료 처리를 마쳤습니다.";
        return ResponseEntity.ok(Map.of(
                "message", message,
                "data", response));
    }

    @ExceptionHandler(PaymentAmountCheckException.class)
    public ResponseEntity<CustomErrorResponse> askToCheckAmount(PaymentAmountCheckException notice, HttpServletRequest request) {
        return ResponseEntity.status(notice.getHttpStatus()).body(CustomErrorResponse.of(notice.getHttpStatus(), notice.getMessage(),
                PaymentAmountCheckException.CODE, request.getRequestURI(), notice.getAmounts()));
    }

    @Operation(summary = "수납 취소",
            description = "원무도 PAYMENT_CANCEL 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping("/{paymentId}/cancel")
    @AuthRole(value = { "STAFF", "ADMIN" }, permissions = {"PAYMENT_VIEW", "PAYMENT_CANCEL"})
    public ResponseEntity<Map<String, Object>> cancelPayment(
            @PathVariable Long paymentId,
            @Valid @RequestBody PaymentCancelRequest request,
            @AuthUser Long userId) {
        financePermissionService.require(userId, FinancePermission.PAYMENT_CANCEL);
        PaymentResponse response = paymentService.cancelPayment(paymentId, request);
        return ResponseEntity.ok(Map.of(
                "message", "결제를 취소했습니다.",
                "data", response));
    }

    @Operation(summary = "수납 환불",
            description = "같은 요청이 두 번 처리되지 않게 X-Idempotency-Key 를 보낼 수 있다. 원무도 PAYMENT_REFUND 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping("/{paymentId}/refund")
    @AuthRole(value = { "STAFF", "ADMIN" }, permissions = {"PAYMENT_VIEW", "PAYMENT_REFUND"})
    public ResponseEntity<Map<String, Object>> refundPayment(
            @PathVariable Long paymentId,
            @Valid @RequestBody PaymentRefundRequest request,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String requestKey,
            @AuthUser Long userId) {
        financePermissionService.require(userId, FinancePermission.PAYMENT_REFUND);
        PaymentResponse response = paymentService.refundPayment(paymentId, request, requestKey);
        return ResponseEntity.ok(Map.of(
                "message", "환불 처리를 완료했습니다.",
                "data", response));
    }

    @Operation(summary = "받을 금액 계산",
            description = "하루 안에 확인해 저장한 자격이 있으면 그 값을 쓰고 없으면 새로 조회한다. 자격을 확인하지 못하거나 자격은 있는데 금액을 정하는 종류가 비어 있거나 모르는 값이면 전액 본인 부담으로 계산하지 않고 400 으로 답한다. "
                    + "조회가 실패했으면 잠시 뒤 다시 시도하라고 답하고 종류를 알 수 없으면 막힌 까닭과 직원이 확인할 항목을 답한다")
    @GetMapping("/calculate")
    @AuthRole(value = { "STAFF", "ADMIN", "DOCTOR" }, permissions = {"PAYMENT_VIEW"})
    public ResponseEntity<Map<String, Object>> calculatePaymentAmount(
            @AuthUser Long userId,
            @RequestParam Long treatmentId,
            @RequestParam Long patientNo,
            @RequestParam(value = "reason", required = false) String reason) {
        PaymentCalculationResult result = paymentService.readPaymentCalculation(userId, treatmentId, patientNo, reason);
        return ResponseEntity.ok(Map.of(
                "message", "결제 금액을 계산했습니다.",
                "data", result));
    }

    @Operation(summary = "일별 수납 통계 조회", description = UNDECIDED_RULE)
    @GetMapping("/statistics/daily")
    @AuthRole({ "STAFF", "ADMIN" })
    public ResponseEntity<Map<String, Object>> getDailyStatistics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        LocalDate targetDate = date != null ? date : LocalDate.now();
        DailyPaymentStatistics statistics = paymentStatisticsService.getDailyStatistics(targetDate);
        return ResponseEntity.ok(Map.of(
                "message", "일별 결제 통계를 조회했습니다.",
                "data", statistics));
    }

    @Operation(summary = "기간별 수납 통계 조회", description = UNDECIDED_RULE)
    @GetMapping("/statistics/period")
    @AuthRole({ "STAFF", "ADMIN" })
    public ResponseEntity<Map<String, Object>> getPeriodStatistics(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        PeriodPaymentStatistics statistics = paymentStatisticsService.getPeriodStatistics(startDate, endDate);
        return ResponseEntity.ok(Map.of(
                "message", "기간별 결제 통계를 조회했습니다.",
                "data", statistics));
    }

    @Operation(summary = "미납 통계 조회",
            description = "금액이 정해진 미수납과 일부 수납의 건수와 금액이다. " + UNDECIDED_RULE)
    @GetMapping("/statistics/unpaid")
    @AuthRole({ "STAFF", "ADMIN" })
    public ResponseEntity<Map<String, Object>> getUnpaidStatistics() {
        UnpaidPaymentStatistics statistics = paymentStatisticsService.getUnpaidStatistics();
        return ResponseEntity.ok(Map.of(
                "message", "미수 결제 통계를 조회했습니다.",
                "data", statistics));
    }

    @Operation(summary = "수납 목록 엑셀 내려받기",
            description = "본인 부담금이 정해지지 않은 수납은 금액을 0 이 아니라 빈칸으로 적는다")
    @GetMapping("/export")
    @AuthRole({ "STAFF", "ADMIN" })
    public void exportPayments(
            @AuthUser Long userId,
            @RequestParam(value = "reason", required = false) String reason,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) PaymentStatus status,
            HttpServletResponse response) throws IOException {

        List<PaymentEntity> payments = paymentService.readPaymentsForExport(userId, startDate, endDate, status, reason);

        List<String> headers = List.of(
                "결제ID",
                "환자번호",
                "환자명",
                "진료ID",
                "결제상태",
                "총금액",
                "본인부담금",
                "보험금",
                "현재수납금",
                "잔여수납금",
                "결제수단",
                "결제일시"
        );

        List<Map<String, Object>> data = payments.stream()
                .map(payment -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("결제ID", payment.getPaymentId());
                    row.put("환자번호", payment.getPatientEntity() != null ? payment.getPatientEntity().getPatientNo() : "");
                    row.put("환자명", payment.getPatientEntity() != null ? payment.getPatientEntity().getPatientName() : "");
                    row.put("진료ID", payment.getTreatmentEntity() != null ? payment.getTreatmentEntity().getTreatmentId() : "");
                    row.put("결제상태", payment.getPaymentStatus() != null ? payment.getPaymentStatus().name() : "");
                    row.put("총금액", payment.getPaymentTotalAmount() != null ? payment.getPaymentTotalAmount() : 0);
                    row.put("본인부담금", payment.getPaymentSelfPay() != null ? payment.getPaymentSelfPay() : "");
                    row.put("보험금", payment.getPaymentInsuranceMoney() != null ? payment.getPaymentInsuranceMoney() : "");
                    row.put("현재수납금", payment.getPaymentCurrentMoney() != null ? payment.getPaymentCurrentMoney() : 0);
                    row.put("잔여수납금", payment.getPaymentRemainMoney() != null ? payment.getPaymentRemainMoney() : "");
                    row.put("결제수단", payment.getPaymentMethod() != null ? payment.getPaymentMethod().name() : "");
                    row.put("결제일시", payment.getPaymentDate() != null ? payment.getPaymentDate().toString() : "");
                    return row;
                })
                .toList();

        String filename = "payments_" + LocalDate.now() + ".xlsx";
        excelExportService.exportToExcel(headers, data, filename, response);
    }
}
