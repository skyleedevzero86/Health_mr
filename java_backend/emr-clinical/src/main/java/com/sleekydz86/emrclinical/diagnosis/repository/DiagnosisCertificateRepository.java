package com.sleekydz86.emrclinical.diagnosis.repository;

import com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface DiagnosisCertificateRepository extends JpaRepository<DiagnosisCertificateEntity, Long> {

    Optional<DiagnosisCertificateEntity> findByCertificateNumberAndInttCd(String certificateNumber, String inttCd);

    @Query("SELECT d FROM DiagnosisCertificateEntity d WHERE d.patient.patientNo.value = :patientId AND d.inttCd = :inttCd")
    Page<DiagnosisCertificateEntity> findByPatient_IdAndInttCd(@Param("patientId") Long patientId,
            @Param("inttCd") String inttCd, Pageable pageable);

    @Query("SELECT d FROM DiagnosisCertificateEntity d WHERE d.doctor.id = :doctorId AND d.inttCd = :inttCd")
    Page<DiagnosisCertificateEntity> findByDoctor_IdAndInttCd(@Param("doctorId") Long doctorId,
            @Param("inttCd") String inttCd, Pageable pageable);

    @Query("SELECT d FROM DiagnosisCertificateEntity d WHERE d.certificateId = :id AND d.inttCd = :inttCd")
    Optional<DiagnosisCertificateEntity> findByIdAndInttCd(@Param("id") Long id, @Param("inttCd") String inttCd);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_READ)
    @Query("SELECT d FROM DiagnosisCertificateEntity d WHERE d.certificateId = :id AND d.inttCd = :inttCd")
    Optional<DiagnosisCertificateEntity> findByIdAndInttCdForShare(@Param("id") Long id, @Param("inttCd") String inttCd);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM DiagnosisCertificateEntity d WHERE d.certificateId = :id AND d.inttCd = :inttCd")
    Optional<DiagnosisCertificateEntity> findByIdAndInttCdForUpdate(@Param("id") Long id, @Param("inttCd") String inttCd);

    @Query("SELECT d FROM DiagnosisCertificateEntity d WHERE d.patient.patientNo.value = :patientNo")
    List<DiagnosisCertificateEntity> findByPatientNo(@Param("patientNo") Long patientNo);

    @Query("SELECT d FROM DiagnosisCertificateEntity d WHERE d.patient.patientNo.value = :patientNo AND d.inttCd = :inttCd")
    List<DiagnosisCertificateEntity> findListByPatientNoAndInttCd(@Param("patientNo") Long patientNo,
            @Param("inttCd") String inttCd);

    List<DiagnosisCertificateEntity> findByDiagnosisDateBetween(LocalDate start, LocalDate end);

    long countByDiagnosisDateBetween(LocalDate start, LocalDate end);
}
