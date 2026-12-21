package com.sleekydz86.emrclinical.diagnosis.numbering;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface DiagnosisCertificateCounterRepository extends JpaRepository<DiagnosisCertificateCounterEntity, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM DiagnosisCertificateCounter c WHERE c.counterKey = :counterKey")
    Optional<DiagnosisCertificateCounterEntity> findForUpdate(@Param("counterKey") String counterKey);
}
