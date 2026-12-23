package com.sleekydz86.support.examination.repository;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.support.equipment.entity.EquipmentEntity;
import com.sleekydz86.support.examination.entity.ExaminationEntity;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface ExaminationRepository extends BaseRepository<ExaminationEntity, Long> {

    Optional<ExaminationEntity> findByExaminationId(Long examinationId);

    ExaminationEntity findByExaminationName(String examinationName);

    List<ExaminationEntity> findAllByEquipmentEntityAndInttCd(EquipmentEntity equipment, String inttCd);
    List<ExaminationEntity> findAllByInttCd(String inttCd);

    @Query(value = "SELECT (SELECT COUNT(*) FROM examination_result WHERE examination_id = :id) "
            + "+ (SELECT COUNT(*) FROM examination_journal WHERE examination_id = :id) "
            + "+ (SELECT COUNT(*) FROM blood_bank WHERE examination_id = :id) "
            + "+ (SELECT COUNT(*) FROM examination_schedule WHERE examination_id = :id)", nativeQuery = true)
    long countRecords(@Param("id") Long id);
}
