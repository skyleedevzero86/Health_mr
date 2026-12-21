package com.sleekydz86.finance.certfee;

public record CertificateFeeClosedEvent(String inttCd, String docType, Long certificateId, Long feeId, String reason) {
}
