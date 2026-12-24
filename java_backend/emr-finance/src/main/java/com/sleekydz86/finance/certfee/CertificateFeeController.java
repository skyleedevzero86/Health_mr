package com.sleekydz86.finance.certfee;

import com.sleekydz86.finance.permission.grant.FinancePermission;
import com.sleekydz86.finance.permission.grant.FinancePermissionService;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.finance.certfee.CertificateFeeDtos.BillRequest;
import com.sleekydz86.finance.certfee.CertificateFeeDtos.CloseRequest;
import com.sleekydz86.finance.certfee.CertificateFeeDtos.FeeResponse;
import com.sleekydz86.finance.certfee.CertificateFeeDtos.PayRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/certificate-fees")
@RequiredArgsConstructor
public class CertificateFeeController {

    private final FinancePermissionService financePermissionService;
    private final CertificateFeeService service;

    @PostMapping
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW", "FEE_BILL"})
    public ResponseEntity<FeeResponse> bill(@AuthUser Long userId, @RequestBody BillRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(FeeResponse.of(service.bill(userId, request == null ? null : request.certificateId())));
    }

    @GetMapping("/refund-pending")
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW"})
    public ResponseEntity<org.springframework.data.domain.Page<FeeResponse>> refundPending(
            @org.springframework.web.bind.annotation.RequestParam(value = "page", defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(value = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok(service.listRefundPending(page, size).map(FeeResponse::of));
    }

    @GetMapping("/{feeId}")
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW"})
    public ResponseEntity<FeeResponse> get(@PathVariable("feeId") Long feeId) {
        return ResponseEntity.ok(FeeResponse.of(service.get(feeId)));
    }

    @GetMapping("/by-certificate/{certificateId}")
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW"})
    public ResponseEntity<FeeResponse> getByCertificate(@PathVariable("certificateId") Long certificateId) {
        return ResponseEntity.ok(FeeResponse.of(service.getByCertificate(certificateId)));
    }

    @PostMapping("/{feeId}/pay")
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW", "CASH_COLLECT"})
    public ResponseEntity<FeeResponse> pay(@AuthUser Long userId, @PathVariable("feeId") Long feeId,
                                           @RequestBody PayRequest request) {
        financePermissionService.require(userId, FinancePermission.CASH_COLLECT);
        return ResponseEntity.ok(FeeResponse.of(
                service.pay(userId, feeId, request.version(), request.paymentMethod(), request.approvalNumber(),
                        request.paidAmount())));
    }

    @PostMapping("/{feeId}/cancel")
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW", "FEE_CANCEL"})
    public ResponseEntity<FeeResponse> cancel(@AuthUser Long userId, @PathVariable("feeId") Long feeId,
                                              @RequestBody CloseRequest request) {
        return ResponseEntity.ok(FeeResponse.of(service.cancel(userId, feeId, request.version(), request.reason())));
    }

    @PostMapping("/{feeId}/waive")
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW", "FEE_WAIVE"})
    public ResponseEntity<FeeResponse> waive(@AuthUser Long userId, @PathVariable("feeId") Long feeId,
                                             @RequestBody CloseRequest request) {
        return ResponseEntity.ok(FeeResponse.of(service.waive(userId, feeId, request.version(), request.reason())));
    }

    @PostMapping("/{feeId}/refund")
    @AuthRole(value = {"STAFF"}, permissions = {"FEE_VIEW", "FEE_REFUND"})
    public ResponseEntity<FeeResponse> refund(@AuthUser Long userId, @PathVariable("feeId") Long feeId,
                                              @RequestBody CloseRequest request) {
        return ResponseEntity.ok(FeeResponse.of(service.refund(userId, feeId, request.version(), request.reason())));
    }
}
