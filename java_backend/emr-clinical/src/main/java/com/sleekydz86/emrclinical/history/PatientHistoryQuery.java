package com.sleekydz86.emrclinical.history;

import com.sleekydz86.emrclinical.checkin.entity.CheckInEntity;
import com.sleekydz86.emrclinical.checkin.repository.CheckInRepository;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.emrclinical.prescription.repository.PrescriptionRepository;
import com.sleekydz86.emrclinical.reservation.entity.ReservationEntity;
import com.sleekydz86.emrclinical.reservation.repository.ReservationRepository;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class PatientHistoryQuery {

    private final CheckInRepository checkInRepository;
    private final ReservationRepository reservationRepository;
    private final TreatmentRepository treatmentRepository;
    private final PrescriptionRepository prescriptionRepository;

    public List<CheckInEntity> checkIns(Long patientNo, String institution) {
        return checkInRepository.findByPatientNoAndInttCd(patientNo, institution);
    }

    public Page<ReservationEntity> reservations(Long patientNo, String institution, Pageable pageable) {
        return reservationRepository.findByPatientNoAndInttCd(patientNo, institution, pageable);
    }

    public Page<TreatmentEntity> treatments(Long patientNo, String institution, Pageable pageable) {
        return treatmentRepository.findByPatientNoAndInttCd(patientNo, institution, pageable);
    }

    public Page<PrescriptionEntity> prescriptions(Long patientNo, String institution, Pageable pageable) {
        return prescriptionRepository.findByPatientNoAndInttCd(patientNo, institution, pageable);
    }
}
