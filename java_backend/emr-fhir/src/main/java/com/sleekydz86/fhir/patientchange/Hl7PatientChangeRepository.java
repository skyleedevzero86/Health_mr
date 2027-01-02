package com.sleekydz86.fhir.patientchange;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface Hl7PatientChangeRepository extends JpaRepository<Hl7PatientChangeEntity, Long> {

    boolean existsByMessageIdAndInttCdNot(Long messageId, String inttCd);

    @Query("""
            SELECT new com.sleekydz86.fhir.patientchange.PatientChangeRow(c.changeId, c.status, c.patientNo, m.sendingApp, m.sendingFacility,
                   m.messageType, c.sentAt, c.createdAt, c.decidedAt)
            FROM Hl7PatientChange c JOIN Hl7InboundMessage m ON m.messageId = c.messageId
            WHERE c.inttCd = :inttCd AND c.status = :status
            """)
    Page<PatientChangeRow> findRows(@Param("inttCd") String inttCd, @Param("status") PatientChangeStatus status, Pageable pageable);

    Optional<Hl7PatientChangeEntity> findByChangeIdAndInttCd(Long changeId, String inttCd);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Hl7PatientChange c WHERE c.changeId = :changeId AND c.inttCd = :inttCd")
    Optional<Hl7PatientChangeEntity> findForDecision(@Param("changeId") Long changeId, @Param("inttCd") String inttCd);

    @Query("""
            SELECT COUNT(c) > 0 FROM Hl7PatientChange c
            WHERE c.inttCd = :inttCd AND c.patientNo = :patientNo AND c.status <> com.sleekydz86.fhir.patientchange.PatientChangeStatus.REJECTED
              AND (c.sentAt > :sentAt OR (c.sentAt = :sentAt AND c.changeId > :changeId)
                   OR (c.sentAt IS NULL AND c.changeId > :changeId AND c.status = com.sleekydz86.fhir.patientchange.PatientChangeStatus.PENDING))
            """)
    boolean existsNewer(@Param("inttCd") String inttCd, @Param("patientNo") Long patientNo,
                        @Param("sentAt") LocalDateTime sentAt, @Param("changeId") Long changeId);
}
