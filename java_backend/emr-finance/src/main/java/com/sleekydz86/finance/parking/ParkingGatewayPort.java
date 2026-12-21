package com.sleekydz86.finance.parking;

import java.time.LocalDateTime;

public interface ParkingGatewayPort {

    SettlementResult requestExemption(ExemptionRequest request);

    record ExemptionRequest(Long passId, String inttCd, String vehicleNo, int exemptMinutes, LocalDateTime usedAt) {

        @Override
        public String toString() {
            return "ExemptionRequest[passId=" + passId + ", inttCd=" + inttCd + ", exemptMinutes=" + exemptMinutes
                    + ", usedAt=" + usedAt + "]";
        }
    }

    record SettlementResult(String externalStatus, String externalReference) {
    }
}
