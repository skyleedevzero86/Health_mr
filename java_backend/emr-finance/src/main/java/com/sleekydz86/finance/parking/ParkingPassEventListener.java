package com.sleekydz86.finance.parking;

import com.sleekydz86.core.event.domain.DiagnosisCertificateRevokedEvent;
import com.sleekydz86.finance.certfee.CertificateFeeClosedEvent;
import com.sleekydz86.finance.certfee.CertificateFeeService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ParkingPassEventListener {

    private final ParkingPassService passService;
    private final CertificateFeeService feeService;

    @EventListener
    public void onCertificateRevoked(DiagnosisCertificateRevokedEvent event) {
        feeService.handleCertificateRevoked(event.inttCd(), event.certificateId());
        passService.onCertificateRevoked(event.inttCd(), event.certificateId());
    }

    @EventListener
    public void onFeeClosed(CertificateFeeClosedEvent event) {
        passService.onFeeClosed(event.inttCd(), event.certificateId(), event.reason());
    }
}
