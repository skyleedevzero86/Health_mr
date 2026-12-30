package com.sleekydz86.domain.user.service;

import com.sleekydz86.domain.user.entity.MedicalLicenseEntity;
import com.sleekydz86.domain.user.repository.MedicalLicenseRepository;
import com.sleekydz86.domain.user.type.LicenseKind;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class ProfessionalLicenseQuery {

    private final MedicalLicenseRepository licenseRepository;

    public record License(LicenseKind kind, String number) {

        private static final License NONE = new License(LicenseKind.DOCTOR, null);

        private static License from(MedicalLicenseEntity license) {
            return new License(license.getLicenseKind(), license.getLicenseNumber());
        }
    }

    public License usable(Long userId) {
        return licenseRepository.findUsable(userId).stream().findFirst().map(License::from).orElse(License.NONE);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void holdForSigning(Long userId) {
        licenseRepository.holdForSigning(userId);
    }
}
