package com.sleekydz86.care.document.repository;

import com.sleekydz86.care.document.entity.MedicalDocumentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MedicalDocumentRepository extends JpaRepository<MedicalDocumentEntity, Long> {
}
