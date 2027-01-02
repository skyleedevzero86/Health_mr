package com.sleekydz86.finance.payment.controller;

import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.finance.payment.dto.CoverageConfirmRequest;
import com.sleekydz86.finance.payment.dto.CoverageConfirmResponse;
import com.sleekydz86.finance.payment.service.PaymentCoverageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "수납")
@RestController
@RequestMapping("/api/payment/coverage")
@RequiredArgsConstructor
public class PaymentCoverageController {

    private final PaymentCoverageService coverageService;

    @Operation(summary = "급여 구분 확인",
            description = "급여 구분이 비어 있어 금액을 정하지 못한 미수납과 일부 수납의 진료비에 구분을 정하고 금액을 다시 계산한다. "
                    + "원무도 POLICY_MANAGE 권한이 있어야 한다. 시스템 관리자는 없어도 된다. 구분이 빈 진료비를 모두 보내야 하고 이미 정해진 구분과 완납한 수납은 바꾸지 않는다. "
                    + "바꾸기 전과 뒤와 사유를 감사 기록에 남긴다")
    @PutMapping("/{treatmentId}")
    @AuthRole({"STAFF"})
    public CoverageConfirmResponse confirm(@AuthUser Long userId, @PathVariable Long treatmentId,
                                           @Valid @RequestBody CoverageConfirmRequest request) {
        return coverageService.confirm(userId, treatmentId, request);
    }
}
