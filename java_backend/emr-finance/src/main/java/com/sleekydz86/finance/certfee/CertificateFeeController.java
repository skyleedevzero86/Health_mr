package com.sleekydz86.finance.certfee;

import com.sleekydz86.finance.permission.grant.FinancePermission;
import com.sleekydz86.finance.permission.grant.FinancePermissionService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.finance.certfee.CertificateFeeDtos.BillRequest;
import com.sleekydz86.finance.certfee.CertificateFeeDtos.CloseRequest;
import com.sleekydz86.finance.certfee.CertificateFeeDtos.FeeResponse;
import com.sleekydz86.finance.certfee.CertificateFeeDtos.PayRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "제증명 수수료")
@RestController
@RequestMapping("/api/certificate-fees")
@RequiredArgsConstructor
public class CertificateFeeController {

    private final FinancePermissionService financePermissionService;
    private final CertificateFeeService service;

    @Operation(summary = "제증명 수수료 청구")
    @ApiResponse(responseCode = "201", description = "등록됨", useReturnTypeSchema = true)
    @PostMapping
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW", "FEE_BILL"})
    public ResponseEntity<FeeResponse> bill(@AuthUser Long userId, @RequestBody BillRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(FeeResponse.of(service.bill(userId, request == null ? null : request.certificateId())));
    }

    @Operation(summary = "환불 대기 수수료 목록 조회")
    @GetMapping("/refund-pending")
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW"})
    public ResponseEntity<org.springframework.data.domain.Page<FeeResponse>> refundPending(
            @org.springframework.web.bind.annotation.RequestParam(value = "page", defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(value = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok(service.listRefundPending(page, size).map(FeeResponse::of));
    }

    @Operation(summary = "수수료 상세 조회")
    @GetMapping("/{feeId}")
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW"})
    public ResponseEntity<FeeResponse> get(@PathVariable("feeId") Long feeId) {
        return ResponseEntity.ok(FeeResponse.of(service.get(feeId)));
    }

    @Operation(summary = "제증명 번호로 수수료 조회")
    @GetMapping("/by-certificate/{certificateId}")
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW"})
    public ResponseEntity<FeeResponse> getByCertificate(@PathVariable("certificateId") Long certificateId) {
        return ResponseEntity.ok(FeeResponse.of(service.getByCertificate(certificateId)));
    }

    @Operation(summary = "수수료 수납",
            description = "원무도 CASH_COLLECT 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping("/{feeId}/pay")
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW", "CASH_COLLECT"})
    public ResponseEntity<FeeResponse> pay(@AuthUser Long userId, @PathVariable("feeId") Long feeId,
                                           @RequestBody PayRequest request) {
        financePermissionService.require(userId, FinancePermission.CASH_COLLECT);
        return ResponseEntity.ok(FeeResponse.of(
                service.pay(userId, feeId, request.version(), request.paymentMethod(), request.approvalNumber(),
                        request.paidAmount())));
    }

    @Operation(summary = "수수료 청구 취소",
            description = "원무도 FEE_CANCEL 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping("/{feeId}/cancel")
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW", "FEE_CANCEL"})
    public ResponseEntity<FeeResponse> cancel(@AuthUser Long userId, @PathVariable("feeId") Long feeId,
                                              @RequestBody CloseRequest request) {
        return ResponseEntity.ok(FeeResponse.of(service.cancel(userId, feeId, request.version(), request.reason())));
    }

    @Operation(summary = "수수료 면제",
            description = "원무도 FEE_WAIVE 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping("/{feeId}/waive")
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW", "FEE_WAIVE"})
    public ResponseEntity<FeeResponse> waive(@AuthUser Long userId, @PathVariable("feeId") Long feeId,
                                             @RequestBody CloseRequest request) {
        return ResponseEntity.ok(FeeResponse.of(service.waive(userId, feeId, request.version(), request.reason())));
    }

    @Operation(summary = "수수료 환불",
            description = "원무도 FEE_REFUND 권한이 있어야 한다. 시스템 관리자는 없어도 된다")
    @PostMapping("/{feeId}/refund")
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW", "FEE_REFUND"})
    public ResponseEntity<FeeResponse> refund(@AuthUser Long userId, @PathVariable("feeId") Long feeId,
                                              @RequestBody CloseRequest request) {
        return ResponseEntity.ok(FeeResponse.of(service.refund(userId, feeId, request.version(), request.reason())));
    }
}
