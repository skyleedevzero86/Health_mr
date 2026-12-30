package com.sleekydz86.care.signeddocument.repository;

import com.sleekydz86.care.signeddocument.entity.SignedDocumentFileEntity;
import com.sleekydz86.core.file.document.DocumentFormat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SignedDocumentFileRepository extends JpaRepository<SignedDocumentFileEntity, Long> {

    List<SignedDocumentFileEntity> findBySignedIdInOrderByFileId(Collection<Long> signedIds);

    Optional<SignedDocumentFileEntity> findBySignedIdAndFileFormat(Long signedId, DocumentFormat fileFormat);

    @Query(value = "SELECT f.file_id FROM signed_document_file f WHERE f.object_key = :objectKey FOR SHARE", nativeQuery = true)
    Optional<Long> lockByObjectKey(@Param("objectKey") String objectKey);
}
