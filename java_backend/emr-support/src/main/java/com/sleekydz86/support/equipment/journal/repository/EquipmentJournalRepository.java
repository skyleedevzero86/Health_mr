package com.sleekydz86.support.equipment.journal.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.support.equipment.entity.EquipmentJournalEntity;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.util.List;

@Repository
public interface EquipmentJournalRepository extends BaseRepository<EquipmentJournalEntity, Long> {

    List<EquipmentJournalEntity> findByEquipmentEntity_EquipmentIdAndInttCd(Long equipmentId, String inttCd);

    List<EquipmentJournalEntity> findByUserEntity_IdAndInttCd(Long userId, String inttCd);

    List<EquipmentJournalEntity> findByEquipmentInspectionDateAndInttCd(LocalDate inspectionDate, String inttCd);

    List<EquipmentJournalEntity> findByEquipmentEntity_EquipmentIdAndEquipmentInspectionDateBetweenAndInttCd(
            Long equipmentId, LocalDate start, LocalDate end, String inttCd);
}

