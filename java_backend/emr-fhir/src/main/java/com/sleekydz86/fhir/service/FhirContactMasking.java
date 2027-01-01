package com.sleekydz86.fhir.service;

import com.sleekydz86.core.security.encryption.UnreadableValue;
import com.sleekydz86.core.security.masking.annotation.Sensitive;
import com.sleekydz86.core.security.masking.service.DataMaskingService;
import com.sleekydz86.domain.patient.dto.PatientDetailResponse;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.fhir.mapper.FhirContact;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class FhirContactMasking {

    private static final String ADMIN = "ADMIN";

    private final DataMaskingService dataMaskingService;

    record StaffContact(@Sensitive(type = Sensitive.MaskingType.PHONE) String phone,
                        @Sensitive(type = Sensitive.MaskingType.EMAIL) String email) {
    }

    public FhirContact patientDetail(PatientEntity patient) {
        return patient(patient, currentRoles());
    }

    public FhirContact patientSearch(PatientEntity patient) {
        return patient(patient, currentRoles().contains(ADMIN) ? Set.of(ADMIN) : Set.of());
    }

    public FhirContact staff(UserEntity user) {
        StaffContact contact = new StaffContact(user.getTelNumValue(), user.getEmailValue());
        if (!currentRoles().contains(ADMIN)) {
            contact = (StaffContact) dataMaskingService.maskCopy(contact, Set.of());
        }
        return new FhirContact(null, UnreadableValue.orNull(contact.phone()), UnreadableValue.orNull(contact.email()));
    }

    private FhirContact patient(PatientEntity patient, Set<String> roles) {
        PatientDetailResponse detail = PatientDetailResponse.from(patient);
        if (!roles.contains(ADMIN)) {
            detail = (PatientDetailResponse) dataMaskingService.maskCopy(detail, roles);
        }
        return new FhirContact(detail.patientAddress(), UnreadableValue.orNull(detail.patientTel()),
                UnreadableValue.orNull(detail.patientEmail()));
    }

    private static Set<String> currentRoles() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return Set.of();
        }
        return authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority().replace("ROLE_", ""))
                .collect(Collectors.toSet());
    }
}
