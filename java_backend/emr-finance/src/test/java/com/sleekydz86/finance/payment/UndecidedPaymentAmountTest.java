package com.sleekydz86.finance.payment;

import com.sleekydz86.core.file.excel.export.ExcelExportService;
import com.sleekydz86.core.notification.service.NotificationService;
import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.finance.common.valueobject.Money;
import com.sleekydz86.finance.payment.controller.PaymentController;
import com.sleekydz86.finance.payment.dto.PaymentExportRow;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.service.PaymentNotificationService;
import com.sleekydz86.finance.payment.service.PaymentService;
import com.sleekydz86.finance.type.PaymentStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UndecidedPaymentAmountTest {

    @Mock NotificationService mail;
    @Mock PaymentService payments;
    @Mock ExcelExportService excel;

    private static PaymentEntity payment(Money selfPay, Money insurance) {
        PatientEntity patient = mock(PatientEntity.class);
        lenient().when(patient.getPatientEmailValue()).thenReturn("patient@example.com");
        lenient().when(patient.getPatientName()).thenReturn("이가온");
        return PaymentEntity.builder()
                .paymentId(3L)
                .treatmentEntity(mock(TreatmentEntity.class))
                .patientEntity(patient)
                .paymentStatus(PaymentStatus.UNPAID)
                .paymentTotalAmount(Money.of(50000L))
                .paymentSelfPay(selfPay)
                .paymentInsuranceMoney(insurance)
                .paymentRemainMoney(selfPay)
                .paymentDate(LocalDateTime.of(2026, 12, 20, 10, 0))
                .build();
    }

    private static PaymentExportRow exported(Money selfPay, Money insurance) {
        return new PaymentExportRow(3L, PatientNumber.of(100L), "이가온", 5L, PaymentStatus.UNPAID, Money.of(50000L),
                selfPay, insurance, null, selfPay, null, LocalDateTime.of(2026, 12, 20, 10, 0));
    }

    @Test
    @DisplayName("본인부담금이 정해지지 않은 수납에는 미납 안내를 보내지 않고 정해진 수납에만 남은 금액을 적어 보낸다")
    void unpaidNoticeIsSentOnlyForDecidedAmount() {
        // given
        PaymentNotificationService notifications = new PaymentNotificationService(mail);

        // when
        notifications.sendUnpaidNotification(payment(null, null));
        notifications.sendUnpaidNotification(payment(Money.of(10000L), Money.of(40000L)));

        // then
        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(mail, times(1)).send(anyString(), anyString(), message.capture());
        assertThat(message.getValue()).contains("미납 금액: 10,000원");
    }

    @Test
    @DisplayName("본인부담금이 정해지지 않은 수납은 엑셀에 0원이 아니라 빈칸으로 적고 정해진 금액은 그대로 적는다")
    void undecidedAmountIsBlankInExcel() throws Exception {
        // given
        List<PaymentExportRow> found = List.of(exported(null, null), exported(Money.of(10000L), Money.of(40000L)));
        doAnswer(call -> {
            Consumer<PaymentExportRow> sink = call.getArgument(5);
            found.forEach(sink);
            return null;
        }).when(payments).exportPayments(eq(9L), isNull(), isNull(), isNull(), isNull(), any());
        List<Map<String, Object>> written = new ArrayList<>();
        doAnswer(call -> {
            Consumer<Consumer<Map<String, Object>>> source = call.getArgument(1);
            source.accept(written::add);
            return null;
        }).when(excel).exportRows(any(), any(), anyString(), any());
        PaymentController controller = new PaymentController(payments, null, excel, null, null, null, null);

        // when
        controller.exportPayments(9L, null, null, null, null, new MockHttpServletResponse());

        // then
        assertThat(written).hasSize(2);
        assertThat(written.get(0)).containsEntry("총금액", Money.of(50000L))
                .containsEntry("본인부담금", "").containsEntry("보험금", "").containsEntry("잔여수납금", "");
        assertThat(written.get(1)).containsEntry("본인부담금", Money.of(10000L))
                .containsEntry("보험금", Money.of(40000L)).containsEntry("잔여수납금", Money.of(10000L));
    }
}
