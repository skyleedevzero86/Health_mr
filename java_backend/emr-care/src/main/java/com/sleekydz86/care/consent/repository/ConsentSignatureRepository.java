package com.sleekydz86.care.consent.repository;

import com.sleekydz86.care.consent.entity.ConsentSignatureEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ConsentSignatureRepository extends JpaRepository<ConsentSignatureEntity, Long> {

    Optional<ConsentSignatureEntity> findByConsentId(Long consentId);
}
