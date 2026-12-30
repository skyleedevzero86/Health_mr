package com.sleekydz86.domain.user.repository;

import com.sleekydz86.domain.user.entity.MedicalLicenseEntity;
import com.sleekydz86.domain.user.type.LicenseKind;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MedicalLicenseRepository extends JpaRepository<MedicalLicenseEntity, Long> {

    Optional<MedicalLicenseEntity> findByLicenseKindAndLicenseNumber(LicenseKind licenseKind, String licenseNumber);

    List<MedicalLicenseEntity> findByProfessionalIdInOrderByLicenseId(List<Long> professionalIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM MedicalLicense l WHERE l.professionalId = :professionalId ORDER BY l.licenseId")
    List<MedicalLicenseEntity> lockByProfessional(@Param("professionalId") Long professionalId);

    @Query("SELECT l FROM MedicalLicense l JOIN ProfessionalAccount a ON a.professionalId = l.professionalId "
            + "WHERE a.activeUser = :userId AND a.linkStatus = com.sleekydz86.domain.user.type.ProfessionalLinkStatus.APPROVED "
            + "AND l.licenseStatus = com.sleekydz86.domain.user.type.LicenseStatus.VALID AND l.verifiedAt IS NOT NULL "
            + "ORDER BY l.licenseId")
    List<MedicalLicenseEntity> findUsable(@Param("userId") Long userId);

    @Query(value = "SELECT l.license_id FROM professional_account a JOIN medical_license l ON l.professional_id = a.professional_id "
            + "WHERE a.active_user = :userId FOR SHARE", nativeQuery = true)
    List<Long> holdForSigning(@Param("userId") Long userId);
}
