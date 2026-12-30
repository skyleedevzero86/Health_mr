package com.sleekydz86.domain.user.entity;

import com.sleekydz86.domain.common.tenant.NotInstitutionOwned;
import com.sleekydz86.domain.user.type.LicenseKind;
import com.sleekydz86.domain.user.type.LicenseStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity(name = "MedicalLicense")
@Table(name = "medical_license", uniqueConstraints = {
        @UniqueConstraint(name = "uk_medical_license_number", columnNames = {"license_kind", "license_number"}),
        @UniqueConstraint(name = "uk_medical_license_professional", columnNames = {"professional_id", "license_kind"})
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@NotInstitutionOwned
public class MedicalLicenseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "license_id")
    private Long licenseId;

    @Column(name = "professional_id", nullable = false, updatable = false)
    private Long professionalId;

    @Enumerated(EnumType.STRING)
    @Column(name = "license_kind", nullable = false, updatable = false, columnDefinition = "VARCHAR(20)")
    private LicenseKind licenseKind;

    @Column(name = "license_number", nullable = false, length = 20, updatable = false)
    private String licenseNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "license_status", nullable = false, columnDefinition = "VARCHAR(12)")
    private LicenseStatus licenseStatus;

    @Column(name = "issued_on", updatable = false)
    private LocalDate issuedOn;

    @Column(name = "verified_at")
    private LocalDateTime verifiedAt;

    @Column(name = "verified_by")
    private Long verifiedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public static MedicalLicenseEntity register(Long professionalId, LicenseKind kind, String number, LocalDate issuedOn) {
        MedicalLicenseEntity license = new MedicalLicenseEntity();
        license.professionalId = professionalId;
        license.licenseKind = kind;
        license.licenseNumber = number;
        license.licenseStatus = LicenseStatus.VALID;
        license.issuedOn = issuedOn;
        license.createdAt = LocalDateTime.now();
        license.updatedAt = license.createdAt;
        return license;
    }

    public void verify(Long adminId) {
        if (verifiedAt == null) {
            verifiedAt = LocalDateTime.now();
            verifiedBy = adminId;
            updatedAt = verifiedAt;
        }
    }

    public void changeStatus(LicenseStatus status) {
        licenseStatus = status;
        updatedAt = LocalDateTime.now();
    }
}
