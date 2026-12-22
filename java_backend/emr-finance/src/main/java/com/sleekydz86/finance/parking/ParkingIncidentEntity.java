package com.sleekydz86.finance.parking;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity(name = "ParkingIncident")
@Table(name = "parking_exemption_incident", uniqueConstraints = @UniqueConstraint(
        name = "uk_parking_incident_pass_type", columnNames = {"pass_id", "incident_type"}),
        indexes = @Index(name = "idx_parking_incident_institution", columnList = "intt_cd, created_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ParkingIncidentEntity {

    public static final String CERTIFICATE_REVOKED_AFTER_USE = "CERTIFICATE_REVOKED_AFTER_USE";
    public static final String FEE_CLOSED_AFTER_USE = "FEE_CLOSED_AFTER_USE";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "incident_id")
    private Long incidentId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "pass_id", nullable = false)
    private Long passId;

    @Column(name = "incident_type", nullable = false, length = 40)
    private String incidentType;

    @Column(name = "detail", length = 200)
    private String detail;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public static ParkingIncidentEntity of(String inttCd, Long passId, String incidentType, String detail,
                                           LocalDateTime now) {
        ParkingIncidentEntity incident = new ParkingIncidentEntity();
        incident.inttCd = inttCd;
        incident.passId = passId;
        incident.incidentType = incidentType;
        incident.detail = detail;
        incident.createdAt = now;
        return incident;
    }
}
