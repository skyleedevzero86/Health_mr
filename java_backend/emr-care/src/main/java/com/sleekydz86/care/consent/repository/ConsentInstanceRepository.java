package com.sleekydz86.care.consent.repository;

import com.sleekydz86.care.consent.entity.ConsentInstanceEntity;
import com.sleekydz86.care.consent.entity.ConsentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ConsentInstanceRepository extends JpaRepository<ConsentInstanceEntity, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM ConsentInstance c WHERE c.consentId = :id")
    Optional<ConsentInstanceEntity> findByIdForUpdate(@Param("id") Long id);

    boolean existsByPatientNo(Long patientNo);

    boolean existsByDocumentId(Long documentId);

    List<ConsentInstanceEntity> findByPatientNoOrderByIssuedAtDesc(Long patientNo);

    boolean existsByCorrectsConsentIdAndStatusIn(Long correctsConsentId, Collection<ConsentStatus> statuses);

    List<ConsentInstanceEntity> findByCorrectsConsentIdOrderByConsentIdAsc(Long correctsConsentId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ConsentInstance c SET c.explanationJson = :json, c.explainedBy = :by, c.explainedAt = :now "
            + "WHERE c.consentId = :id AND c.status = com.sleekydz86.care.consent.entity.ConsentStatus.ISSUED")
    int markExplained(@Param("id") Long id, @Param("json") String explanationJson, @Param("by") Long explainedBy,
                      @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ConsentInstance c SET c.status = com.sleekydz86.care.consent.entity.ConsentStatus.SIGNED, "
            + "c.checksJson = :checks, c.signerType = :type, c.signerName = :name, c.signerRelation = :relation, "
            + "c.signedBy = :by, c.signedAt = :now WHERE c.consentId = :id "
            + "AND c.status = com.sleekydz86.care.consent.entity.ConsentStatus.ISSUED AND c.explanationJson IS NOT NULL")
    int markSigned(@Param("id") Long id, @Param("checks") String checksJson, @Param("type") String signerType,
                   @Param("name") String signerName, @Param("relation") String signerRelation,
                   @Param("by") Long signedBy, @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ConsentInstance c SET c.status = com.sleekydz86.care.consent.entity.ConsentStatus.CONFIRMED, "
            + "c.confirmedBy = :by, c.confirmedAt = :now WHERE c.consentId = :id "
            + "AND c.status = com.sleekydz86.care.consent.entity.ConsentStatus.SIGNED")
    int markConfirmed(@Param("id") Long id, @Param("by") Long confirmedBy, @Param("now") LocalDateTime now);

    boolean existsByCorrectsConsentIdAndStatusAndDocumentIdIsNull(Long correctsConsentId, ConsentStatus status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ConsentInstance c SET c.confirmedBy = :by, c.confirmedAt = :now WHERE c.consentId = :id "
            + "AND c.status = com.sleekydz86.care.consent.entity.ConsentStatus.CONFIRMED AND c.documentId IS NULL "
            + "AND c.confirmedAt < :staleBefore")
    int reclaimStaleConfirm(@Param("id") Long id, @Param("by") Long confirmedBy, @Param("now") LocalDateTime now,
                            @Param("staleBefore") LocalDateTime staleBefore);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ConsentInstance c SET c.documentId = :documentId, c.documentVersion = :versionNo, "
            + "c.pdfSha256 = :sha256 WHERE c.consentId = :id "
            + "AND c.status = com.sleekydz86.care.consent.entity.ConsentStatus.CONFIRMED AND c.documentId IS NULL")
    int attachDocument(@Param("id") Long id, @Param("documentId") Long documentId,
                       @Param("versionNo") int versionNo, @Param("sha256") String sha256);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ConsentInstance c SET c.status = com.sleekydz86.care.consent.entity.ConsentStatus.SIGNED, "
            + "c.confirmedBy = NULL, c.confirmedAt = NULL WHERE c.consentId = :id "
            + "AND c.status = com.sleekydz86.care.consent.entity.ConsentStatus.CONFIRMED AND c.documentId IS NULL")
    int revertConfirm(@Param("id") Long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ConsentInstance c SET c.status = com.sleekydz86.care.consent.entity.ConsentStatus.SUPERSEDED "
            + "WHERE c.consentId = :id AND c.status = com.sleekydz86.care.consent.entity.ConsentStatus.CONFIRMED")
    int supersede(@Param("id") Long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ConsentInstance c SET c.status = com.sleekydz86.care.consent.entity.ConsentStatus.CANCELLED "
            + "WHERE c.consentId = :id AND c.correctsConsentId IS NOT NULL "
            + "AND c.status IN (com.sleekydz86.care.consent.entity.ConsentStatus.ISSUED, "
            + "com.sleekydz86.care.consent.entity.ConsentStatus.SIGNED)")
    int cancelCorrection(@Param("id") Long id);
}
