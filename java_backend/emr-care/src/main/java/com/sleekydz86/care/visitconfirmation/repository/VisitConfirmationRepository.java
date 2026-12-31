package com.sleekydz86.care.visitconfirmation.repository;

import com.sleekydz86.care.visitconfirmation.entity.VisitConfirmationEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface VisitConfirmationRepository extends JpaRepository<VisitConfirmationEntity, Long> {

    boolean existsByPatientNo(Long patientNo);

    Optional<VisitConfirmationEntity> findByConfirmationIdAndInttCd(Long confirmationId, String inttCd);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM VisitConfirmation c WHERE c.confirmationId = :confirmationId AND c.inttCd = :inttCd")
    Optional<VisitConfirmationEntity> lockConfirmation(@Param("confirmationId") Long confirmationId, @Param("inttCd") String inttCd);
}
