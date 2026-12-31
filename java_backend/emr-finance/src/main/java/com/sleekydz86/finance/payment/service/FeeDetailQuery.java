package com.sleekydz86.finance.payment.service;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.finance.medicalfee.entity.CoverageKind;
import com.sleekydz86.finance.medicalfee.repository.MedicalFeeRepository;
import com.sleekydz86.finance.payment.entity.PaymentEntity;
import com.sleekydz86.finance.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;

@Component
@RequiredArgsConstructor
public class FeeDetailQuery {

    private final PaymentRepository paymentRepository;
    private final MedicalFeeRepository medicalFeeRepository;
    private final TreatmentService treatmentService;

    public record Line(Long feeId, String code, String name, Long price, int quantity, long amount, CoverageKind coverage) {
    }

    public record Detail(PaymentEntity payment, List<Line> lines) {

        public long sum() {
            return lines.stream().mapToLong(Line::amount).sum();
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(Long paymentId) {
        String institution = TenantContext.requireTenantId();
        treatmentService.lockStatus(paymentRepository.findTreatmentId(paymentId, institution).orElseThrow(FeeDetailQuery::notFound));
        paymentRepository.findByIdAndInttCdForUpdate(paymentId, institution).orElseThrow(FeeDetailQuery::notFound);
    }

    @Transactional(readOnly = true)
    public Detail detail(Long paymentId) {
        PaymentEntity payment = paymentRepository.findDetailByIdAndInttCd(paymentId, TenantContext.requireTenantId())
                .orElseThrow(FeeDetailQuery::notFound);
        return new Detail(payment, medicalFeeRepository
                .findByTreatmentEntity_TreatmentId(payment.getTreatmentEntity().getTreatmentId()).stream()
                .map(fee -> new Line(fee.getMedicalFeeId(), fee.getMedicalTypeEntity().getMedicalTypeCode(),
                        fee.getMedicalTypeEntity().getMedicalTypeName(), fee.getMedicalFeeAmountValue(), fee.getQuantity(),
                        fee.calculateTotalFee().getValue(), fee.getCoverageKind()))
                .sorted(Comparator.comparing(Line::feeId)).toList());
    }

    private static NotFoundException notFound() {
        return new NotFoundException("수납을 찾을 수 없습니다.");
    }
}
