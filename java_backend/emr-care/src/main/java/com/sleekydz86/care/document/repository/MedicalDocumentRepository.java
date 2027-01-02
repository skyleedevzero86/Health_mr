package com.sleekydz86.care.document.repository;

import com.sleekydz86.care.document.entity.MedicalDocumentEntity;
import com.sleekydz86.care.document.entity.DocumentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface MedicalDocumentRepository extends JpaRepository<MedicalDocumentEntity, Long> {

    boolean existsByPatientNo(Long patientNo);

    Optional<MedicalDocumentEntity> findByDocumentIdAndInttCdAndStatus(Long documentId, String inttCd, DocumentStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM MedicalDocumentEntity d WHERE d.documentId = :documentId AND d.inttCd = :inttCd AND d.status = :status")
    Optional<MedicalDocumentEntity> lockForChange(@Param("documentId") Long documentId, @Param("inttCd") String inttCd,
                                                  @Param("status") DocumentStatus status);

    @Query(value = "SELECT current_version FROM medical_documents WHERE document_id = :documentId AND intt_cd = :inttCd "
            + "AND status = 'ACTIVE' FOR UPDATE", nativeQuery = true)
    Optional<Integer> lockCurrentVersion(@Param("documentId") Long documentId, @Param("inttCd") String inttCd);

    Page<MedicalDocumentEntity> findByPatientNoAndInttCdAndStatusOrderByDocumentIdDesc(
            Long patientNo, String inttCd, DocumentStatus status, Pageable pageable);
}
