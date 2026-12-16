package com.sleekydz86.domain.patient.numbering;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PatientNumberCounterRepository extends JpaRepository<PatientNumberCounterEntity, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM PatientNumberCounter c WHERE c.counterName = :counterName")
    Optional<PatientNumberCounterEntity> findForUpdate(@Param("counterName") String counterName);
}
