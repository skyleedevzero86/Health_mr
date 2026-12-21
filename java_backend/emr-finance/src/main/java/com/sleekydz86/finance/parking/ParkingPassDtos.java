package com.sleekydz86.finance.parking;

import java.time.LocalDate;
import java.time.LocalDateTime;

public final class ParkingPassDtos {

    public static final String SETTLEMENT_NOTE =
            "내부 면제 승인 상태입니다. 외부 주차 시스템과 연결되지 않아 실제 주차비 면제와 정산은 확인되지 않았습니다.";

    private ParkingPassDtos() {
    }

    public record IssueRequest(Long certificateId, String vehicleNo) {
    }

    public record VersionRequest(Long version) {
    }

    public record CancelRequest(Long version, String reason) {
    }

    public record CorrectVehicleRequest(Long version, String vehicleNo, String reason) {
    }

    public record VehicleViewRequest(String reason) {
    }

    public record VehicleViewResponse(Long passId, String vehicleNo) {
    }

    public record PassResponse(Long passId, Long certificateId, String certificateNumber, Long patientNo,
                               String vehicleNoMasked, Integer exemptMinutes, LocalDate passDate,
                               LocalDateTime validUntil, String zoneId, ParkingPassStatus status,
                               String settlementStatus, String settlementNote, Long version,
                               LocalDateTime issuedAt, LocalDateTime usedAt, LocalDateTime closedAt,
                               boolean vehiclePurged) {

        public static PassResponse of(ParkingPassEntity pass) {
            return new PassResponse(pass.getPassId(), pass.getCertificateId(), pass.getCertificateNumber(),
                    pass.getPatientNo(), pass.getVehicleNoMasked(), pass.getExemptMinutes(), pass.getPassDate(),
                    pass.getValidUntil(), pass.getZoneId(), pass.getStatus(), pass.getSettlementStatus(),
                    SETTLEMENT_NOTE, pass.getVersion(), pass.getIssuedAt(), pass.getUsedAt(), pass.getClosedAt(),
                    pass.isVehiclePurged());
        }
    }
}
