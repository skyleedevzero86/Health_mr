package com.sleekydz86.finance.parking;

import org.hibernate.annotations.DynamicUpdate;
import com.sleekydz86.core.security.encryption.EncryptedStringConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity(name = "ParkingPass")
@Table(name = "parking_exemption_pass", uniqueConstraints = {
        @UniqueConstraint(name = "uk_pass_source_once", columnNames = {"source_once_key"}),
        @UniqueConstraint(name = "uk_pass_patient_day", columnNames = {"active_patient_day_key"}),
        @UniqueConstraint(name = "uk_pass_vehicle_day", columnNames = {"active_vehicle_day_key"})
}, indexes = {
        @Index(name = "idx_pass_institution_date", columnList = "intt_cd, pass_date, pass_id"),
        @Index(name = "idx_pass_certificate", columnList = "intt_cd, certificate_id"),
        @Index(name = "idx_pass_status_closed", columnList = "status, closed_at")
})
@DynamicUpdate
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ParkingPassEntity {

    public static final String NOT_LINKED = "NOT_LINKED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "pass_id")
    private Long passId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "certificate_id", nullable = false)
    private Long certificateId;

    @Column(name = "certificate_number", nullable = false, length = 40)
    private String certificateNumber;

    @Column(name = "patient_no", nullable = false)
    private Long patientNo;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "vehicle_no_enc", length = 500)
    private String vehicleNoEnc;

    @Column(name = "vehicle_no_hmac", length = 64)
    private String vehicleNoHmac;

    @Column(name = "vehicle_no_masked", nullable = false, length = 30)
    private String vehicleNoMasked;

    @Column(name = "exempt_minutes", nullable = false)
    private Integer exemptMinutes;

    @Column(name = "pass_date", nullable = false)
    private LocalDate passDate;

    @Column(name = "valid_until", nullable = false)
    private LocalDateTime validUntil;

    @Column(name = "zone_id", nullable = false, length = 40)
    private String zoneId;

    @Column(name = "policy_version", nullable = false, length = 40)
    private String policyVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ParkingPassStatus status;

    @Column(name = "settlement_status", nullable = false, length = 20)
    private String settlementStatus;

    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "source_once_key", nullable = false, length = 80)
    private String sourceOnceKey;

    @Column(name = "active_patient_day_key", length = 100)
    private String activePatientDayKey;

    @Column(name = "active_vehicle_day_key", length = 120)
    private String activeVehicleDayKey;

    @Column(name = "issued_by", nullable = false)
    private Long issuedBy;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private LocalDateTime issuedAt;

    @Column(name = "used_by")
    private Long usedBy;

    @Column(name = "used_at")
    private LocalDateTime usedAt;

    @Column(name = "cancelled_by")
    private Long cancelledBy;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @Column(name = "cancel_reason", length = 200)
    private String cancelReason;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    @Column(name = "vehicle_purged_at")
    private LocalDateTime vehiclePurgedAt;

    public static ParkingPassEntity issue(String inttCd, Long certificateId, String certificateNumber, Long patientNo,
                                          String normalizedVehicleNo, String vehicleHmac, String masked,
                                          int exemptMinutes, LocalDate passDate, LocalDateTime validUntil,
                                          String zoneId, String policyVersion, Long issuedBy, LocalDateTime now) {
        if (inttCd == null || inttCd.isBlank()) {
            throw new IllegalArgumentException("기관 정보 없이는 면제권을 만들 수 없습니다.");
        }
        ParkingPassEntity pass = new ParkingPassEntity();
        pass.inttCd = inttCd;
        pass.certificateId = certificateId;
        pass.certificateNumber = certificateNumber;
        pass.patientNo = patientNo;
        pass.vehicleNoEnc = normalizedVehicleNo;
        pass.vehicleNoHmac = vehicleHmac;
        pass.vehicleNoMasked = masked;
        pass.exemptMinutes = exemptMinutes;
        pass.passDate = passDate;
        pass.validUntil = validUntil;
        pass.zoneId = zoneId;
        pass.policyVersion = policyVersion;
        pass.status = ParkingPassStatus.ISSUED;
        pass.settlementStatus = NOT_LINKED;
        pass.version = 0L;
        pass.sourceOnceKey = sourceOnceKey(inttCd, certificateId);
        pass.activePatientDayKey = patientDayKey(inttCd, patientNo, passDate);
        pass.activeVehicleDayKey = vehicleDayKey(inttCd, vehicleHmac, passDate);
        pass.issuedBy = issuedBy;
        pass.issuedAt = now;
        return pass;
    }

    public static String sourceOnceKey(String inttCd, Long certificateId) {
        return inttCd + ":" + certificateId;
    }

    public static String patientDayKey(String inttCd, Long patientNo, LocalDate date) {
        return inttCd + ":" + patientNo + ":" + date;
    }

    public static String vehicleDayKey(String inttCd, String vehicleHmac, LocalDate date) {
        return inttCd + ":" + vehicleHmac + ":" + date;
    }

    public void correctVehicle(String normalizedVehicleNo, String vehicleHmac, String masked) {
        this.vehicleNoEnc = normalizedVehicleNo;
        this.vehicleNoHmac = vehicleHmac;
        this.vehicleNoMasked = masked;
        this.activeVehicleDayKey = vehicleDayKey(inttCd, vehicleHmac, passDate);
        this.version = this.version + 1;
    }

    public void purgeVehicle(LocalDateTime now) {
        this.vehicleNoEnc = null;
        this.vehicleNoHmac = null;
        this.activeVehicleDayKey = null;
        this.activePatientDayKey = null;
        this.vehiclePurgedAt = now;
    }

    public boolean isVehiclePurged() {
        return vehiclePurgedAt != null || vehicleNoEnc == null;
    }
}
