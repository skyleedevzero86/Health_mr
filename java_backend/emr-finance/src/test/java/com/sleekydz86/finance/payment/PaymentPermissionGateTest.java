package com.sleekydz86.finance.payment;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.file.excel.export.ExcelExportService;
import com.sleekydz86.finance.payment.controller.PaymentController;
import com.sleekydz86.finance.payment.dto.PaymentCancelRequest;
import com.sleekydz86.finance.payment.dto.PaymentCompleteRequest;
import com.sleekydz86.finance.payment.dto.PaymentRefundRequest;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import com.sleekydz86.finance.payment.service.PaymentRegistrationService;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.payment.service.PaymentStatisticsService;
import com.sleekydz86.finance.permission.grant.FinancePermission;
import com.sleekydz86.finance.permission.grant.FinancePermissionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class PaymentPermissionGateTest {

    @Test
    @DisplayName("세부 권한이 없으면 일부 수납과 완료 취소 환불이 수납 처리에 닿지 않는다")
    void deniedUserCannotCompleteCancelOrRefund() {
        // given
        PaymentService paymentService = mock(PaymentService.class);
        FinancePermissionService permissions = mock(FinancePermissionService.class);
        for (FinancePermission permission : new FinancePermission[]{FinancePermission.PAYMENT_COMPLETE,
                FinancePermission.PAYMENT_CANCEL, FinancePermission.PAYMENT_REFUND,
                FinancePermission.CASH_COLLECT}) {
            doThrow(new ForbiddenException("권한 없음")).when(permissions).require(1L, permission);
        }
        PaymentController controller = new PaymentController(paymentService, mock(PaymentStatisticsService.class),
                mock(ExcelExportService.class), mock(PaymentRepository.class),
                mock(PaymentRegistrationService.class), permissions,
                mock(com.sleekydz86.finance.payment.service.PaymentBasisGate.class));

        // when
        // then
        assertThatThrownBy(() -> controller.completePayment(3L, new PaymentCompleteRequest(), 1L))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> controller.cancelPayment(3L, new PaymentCancelRequest("사유"), 1L))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> controller.refundPayment(3L, new PaymentRefundRequest(), "refund-key-0001", 1L))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> controller.updatePayment(3L,
                new com.sleekydz86.finance.payment.dto.PaymentUpdateRequest(), 1L))
                .isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(paymentService);
    }
}
