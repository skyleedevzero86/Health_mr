package com.sleekydz86.finance.payment.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.finance.contract.entity.ContractEntity;
import com.sleekydz86.finance.contract.entity.ContractRelayEntity;
import com.sleekydz86.finance.contract.repository.ContractRelayRepository;
import com.sleekydz86.finance.medicalfee.repository.MedicalFeeRepository;
import com.sleekydz86.finance.payment.dto.PaymentCalculationResult;
import com.sleekydz86.finance.payment.exception.PaymentCoverageUnknownException;
import com.sleekydz86.finance.payment.exception.QualificationTypeException;
import com.sleekydz86.finance.qualification.dto.AllQualificationsResponse;
import com.sleekydz86.finance.qualification.service.QualificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class PaymentCalculationService {

    private static final String QUALIFICATION_UNKNOWN = "자격 정보를 확인하지 못해 금액을 계산할 수 없습니다. 잠시 뒤 다시 시도해 주세요.";

    private final MedicalFeeRepository medicalFeeRepository;
    private final QualificationService qualificationService;
    private final ContractRelayRepository contractRelayRepository;

    public record Rates(double selfPayRate, long discountRate) {

        public boolean paysAll() {
            return selfPayRate >= 1.0;
        }
    }

    public record RateLookup(Optional<Rates> rates, Optional<String> typeProblem) {
        static final RateLookup UNCONFIRMED = new RateLookup(Optional.empty(), Optional.empty());
    }

    public PaymentCalculationResult calculatePaymentAmount(TreatmentEntity treatment, PatientEntity patient) {
        AllQualificationsResponse qualifications = qualificationService.getAllQualifications(patient.getPatientNoValue())
                .onErrorMap(error -> new BusinessException(QUALIFICATION_UNKNOWN, error))
                .block();
        Rates rates = new Rates(calculateSelfPayRate(qualifications),
                findContractDiscountRate(patient.getPatientNoValue()));
        return calculate(currentFees(treatment.getTreatmentId()), rates);
    }

    public Rates verifiedRates(PatientEntity patient) {
        AllQualificationsResponse qualifications = qualificationService
                .getVerifiedQualifications(patient.getPatientNoValue())
                .block(Duration.ofSeconds(10));
        return new Rates(calculateSelfPayRate(qualifications),
                findContractDiscountRate(patient.getPatientNoValue()));
    }

    public RateLookup tryVerifiedRates(PatientEntity patient) {
        try {
            return new RateLookup(Optional.of(verifiedRates(patient)), Optional.empty());
        } catch (QualificationTypeException exception) {
            log.warn("자격은 있지만 종류를 알 수 없어 금액을 정하지 못했습니다");
            return new RateLookup(Optional.empty(), Optional.of(exception.getMessage()));
        } catch (RuntimeException exception) {
            log.warn("자격 정보를 확인하지 못했습니다", exception);
            return RateLookup.UNCONFIRMED;
        }
    }

    public FeeBreakdown currentFees(Long treatmentId) {
        return FeeBreakdown.of(medicalFeeRepository.sumByCoverage(treatmentId));
    }

    public PaymentCalculationResult calculate(FeeBreakdown fees, Rates rates) {
        if (!fees.isDecidedFor(rates)) {
            throw new PaymentCoverageUnknownException();
        }
        long insuranceMoney = fees.covered() - Math.round(fees.covered() * rates.selfPayRate());
        long selfPay = fees.total() - insuranceMoney;
        long discountAmount = Math.min(Math.round(selfPay * rates.discountRate() / 100.0), selfPay);

        return PaymentCalculationResult.builder()
                .totalAmount(fees.total())
                .selfPay(selfPay - discountAmount)
                .insuranceMoney(insuranceMoney)
                .discountAmount(discountAmount)
                .build();
    }

    private double calculateSelfPayRate(AllQualificationsResponse qualifications) {
        if (qualifications == null) {
            throw new BusinessException(QUALIFICATION_UNKNOWN);
        }

        if (qualifications.getBasicLivelihood() != null &&
                qualifications.getBasicLivelihood().getEligible()) {
            return 0.0;
        }

        if (qualifications.getMedicalAssistance() != null &&
                qualifications.getMedicalAssistance().getEligible()) {
            String type = qualifications.getMedicalAssistance().getType();
            if ("1종".equals(type)) {
                return 0.0;
            } else if ("2종".equals(type)) {
                return 0.05;
            }
            throw new QualificationTypeException("의료급여", type, "1종과 2종");
        }

        if (qualifications.getHealthInsurance() != null &&
                qualifications.getHealthInsurance().getEligible()) {
            String type = qualifications.getHealthInsurance().getType();
            if ("일반".equals(type)) {
                return 0.2;
            } else if ("의원".equals(type)) {
                return 0.3;
            } else if ("약국".equals(type)) {
                return 0.5;
            }
            throw new QualificationTypeException("건강보험", type, "일반과 의원과 약국");
        }

        return 1.0;
    }

    private long findContractDiscountRate(Long patientNo) {
        List<ContractRelayEntity> activeContracts = contractRelayRepository
                .findActiveContractRelaysByPatientNo(patientNo);

        ContractEntity contract = activeContracts.stream()
                .filter(PaymentCalculationService::belongsToPatientInstitution)
                .map(ContractRelayEntity::getContractEntity)
                .findFirst()
                .orElse(null);
        if (contract == null) {
            return 0L;
        }
        Long discountRate = contract.getContractDiscount();
        return discountRate != null ? discountRate : 0L;
    }

    private static boolean belongsToPatientInstitution(ContractRelayEntity relay) {
        String contractInstitution = relay.getContractEntity().getInttCd();
        return contractInstitution == null || contractInstitution.equals(relay.getPatientEntity().getInttCd());
    }
}
