package com.sleekydz86.emrclinical.treatment.emergency;

import com.sleekydz86.domain.common.repository.BaseRepository;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface EmergencyTreatmentRepository extends BaseRepository<EmergencyTreatmentEntity, Long> {

    EmergencyTreatmentEntity findByTreatmentId_TreatmentIdAndInttCd(Long treatmentId, String inttCd);

    List<EmergencyTreatmentEntity> findByCheckInEntity_CheckInIdAndInttCd(Long checkInId, String inttCd);
}