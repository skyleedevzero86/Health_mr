package com.sleekydz86.care.consent.fhir;

import com.sleekydz86.care.consent.entity.ConsentInstanceEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ConfirmedConsentRepository extends Repository<ConsentInstanceEntity, Long> {

    String CONFIRMED_FILES = "SELECT new com.sleekydz86.care.consent.fhir.ConfirmedConsent(c, v.sha256, v.contentType, v.sizeBytes, v.uploadedAt) "
            + "FROM ConsentInstance c JOIN DocumentVersionEntity v ON v.document.documentId = c.documentId "
            + "AND v.versionNo = c.documentVersion JOIN v.document d WHERE c.status IN ("
            + "com.sleekydz86.care.consent.entity.ConsentStatus.CONFIRMED, com.sleekydz86.care.consent.entity.ConsentStatus.SUPERSEDED) "
            + "AND d.status = com.sleekydz86.care.document.entity.DocumentStatus.ACTIVE AND d.patientNo = c.patientNo ";

    @Query(CONFIRMED_FILES + "AND c.consentId = :id")
    Optional<ConfirmedConsent> findConfirmedFile(@Param("id") Long id);

    @Query(CONFIRMED_FILES + "AND c.patientNo = :patientNo ORDER BY c.consentId")
    List<ConfirmedConsent> findConfirmedFiles(@Param("patientNo") Long patientNo);
}
