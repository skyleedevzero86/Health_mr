package com.sleekydz86.care.signeddocument.repository;

import com.sleekydz86.care.signeddocument.entity.SignedDocumentEntity;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SignedDocumentRepository extends JpaRepository<SignedDocumentEntity, Long> {

    boolean existsByPatientNo(Long patientNo);

    Optional<SignedDocumentEntity> findBySignedIdAndInttCd(Long signedId, String inttCd);

    @Query("SELECT d.documentKind FROM SignedDocument d WHERE d.signedId = :signedId AND d.inttCd = :inttCd")
    Optional<SignedDocumentKind> findKind(@Param("signedId") Long signedId, @Param("inttCd") String inttCd);

    Optional<SignedDocumentEntity> findByActiveSource(String activeSource);

    List<SignedDocumentEntity> findByInttCdAndDocumentKindAndSourceIdOrderByVersionNoDesc(
            String inttCd, SignedDocumentKind documentKind, Long sourceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM SignedDocument d WHERE d.activeSource = :activeSource")
    Optional<SignedDocumentEntity> lockActive(@Param("activeSource") String activeSource);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM SignedDocument d WHERE d.signedId = :signedId AND d.inttCd = :inttCd")
    Optional<SignedDocumentEntity> lockDocument(@Param("signedId") Long signedId, @Param("inttCd") String inttCd);
}
