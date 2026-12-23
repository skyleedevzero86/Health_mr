package com.sleekydz86.support.examination.journal.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Modifying;
import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.support.examination.entity.BloodBankEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface BloodBankRepository extends BaseRepository<BloodBankEntity, Long> {

    @Query("SELECT b FROM Blood_Bank b WHERE b.patientEntity.patientNo.value = :patientNo AND b.inttCd = :inttCd")
    List<BloodBankEntity> findByPatientEntity_PatientNoAndInttCd(@Param("patientNo") Long patientNo, @Param("inttCd") String inttCd);

    List<BloodBankEntity> findByExaminationEntity_ExaminationId(Long examinationId);

    List<BloodBankEntity> findByTreatmentEntity_TreatmentId(Long treatmentId);

    List<BloodBankEntity> findByUserEntity_Id(Long userId);

    List<BloodBankEntity> findByBloodTypeAndInttCd(String bloodType, String inttCd);

    List<BloodBankEntity> findByExaminationTimeBetween(LocalDateTime start, LocalDateTime end);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Blood_Bank r WHERE r.bloodBankId = :id")
    Optional<BloodBankEntity> lockById(@Param("id") Long id);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE Blood_Bank r SET r.cancelledAt = :at, r.cancelledBy = :actorId, r.cancelReason = :reason "
            + "WHERE r.bloodBankId = :id AND r.cancelledAt IS NULL")
    int cancelIfActive(@Param("id") Long id, @Param("actorId") Long actorId,
                       @Param("at") java.time.LocalDateTime at, @Param("reason") String reason);
}
