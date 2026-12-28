package com.sleekydz86.care.document.repository;

import com.sleekydz86.care.document.entity.MedicalDocumentEntity;
import com.sleekydz86.care.document.entity.DocumentStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MedicalDocumentRepository extends JpaRepository<MedicalDocumentEntity, Long> {

    boolean existsByPatientNo(Long patientNo);

    Optional<MedicalDocumentEntity> findByDocumentIdAndInttCdAndStatus(Long documentId, String inttCd, DocumentStatus status);
}
