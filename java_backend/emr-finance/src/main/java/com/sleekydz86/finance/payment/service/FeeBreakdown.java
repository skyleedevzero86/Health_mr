package com.sleekydz86.finance.payment.service;

import com.sleekydz86.finance.medicalfee.repository.MedicalFeeRepository.CoverageSum;

import java.util.List;

public record FeeBreakdown(long covered, long fullSelfPay, long nonCovered, long unknown) {

    public static FeeBreakdown of(List<CoverageSum> sums) {
        long covered = 0;
        long fullSelfPay = 0;
        long nonCovered = 0;
        long unknown = 0;
        for (CoverageSum sum : sums) {
            long amount = sum.getAmount() != null ? sum.getAmount() : 0L;
            switch (sum.getCoverageKind()) {
                case COVERED -> covered += amount;
                case FULL_SELF_PAY -> fullSelfPay += amount;
                case NON_COVERED -> nonCovered += amount;
                case null -> unknown += amount;
            }
        }
        return new FeeBreakdown(covered, fullSelfPay, nonCovered, unknown);
    }

    public long total() {
        return covered + fullSelfPay + nonCovered + unknown;
    }

    public boolean isOnlyCovered() {
        return fullSelfPay + nonCovered + unknown == 0;
    }

    public boolean isDecidedFor(PaymentCalculationService.Rates rates) {
        return unknown == 0 || rates.paysAll();
    }
}
