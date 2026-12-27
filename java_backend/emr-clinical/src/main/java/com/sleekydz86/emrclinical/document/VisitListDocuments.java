package com.sleekydz86.emrclinical.document;

import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.ListDocument;
import com.sleekydz86.emrclinical.types.CheckInStatus;
import com.sleekydz86.emrclinical.types.PrescriptionStatus;
import com.sleekydz86.emrclinical.types.PrescriptionType;
import com.sleekydz86.emrclinical.types.ReservationStatus;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.emrclinical.types.TreatmentType;

import java.util.List;
import java.util.Map;

final class VisitListDocuments {

    private static final DocumentColumn PATIENT_NO = DocumentColumn.center("환자번호", 22);
    private static final DocumentColumn PATIENT_NAME = DocumentColumn.center("환자명", 28);
    private static final DocumentColumn DEPARTMENT = DocumentColumn.center("진료과", 32);
    private static final DocumentColumn DOCTOR = DocumentColumn.center("담당의", 28);

    static final ListDocument CHECK_INS = new ListDocument("접수 내역", "CheckIn", """
            SELECT c.checkInId, p.patientNo.value, p.patientName, d.name, u.name, c.checkInDate, c.checkInStatus
            FROM CheckIn c JOIN c.patientEntity p LEFT JOIN c.departmentEntity d LEFT JOIN c.userEntity u
            WHERE c.inttCd = :inttCd AND c.checkInDate >= :start AND c.checkInDate < :end
              AND (:patientNo IS NULL OR p.patientNo.value = :patientNo)
              AND (:status IS NULL OR c.checkInStatus = :status)
            ORDER BY c.checkInDate, c.checkInId
            """,
            List.of(DocumentColumn.center("접수번호", 22), PATIENT_NO, PATIENT_NAME, DEPARTMENT, DOCTOR,
                    DocumentColumn.center("접수일시", 36), DocumentColumn.center("상태", 22)),
            Map.of(CheckInStatus.PENDING, "대기 중", CheckInStatus.COMPLETED, "완료", CheckInStatus.CANCELLED, "취소"));

    static final ListDocument RESERVATIONS = new ListDocument("예약 내역", "Reservation", """
            SELECT r.reservationId, p.patientNo.value, p.patientName, u.name, r.reservationDate, r.reservationStatus
            FROM Reservation r JOIN r.patientEntity p LEFT JOIN r.userEntity u
            WHERE r.inttCd = :inttCd AND r.reservationDate >= :start AND r.reservationDate < :end
              AND (:patientNo IS NULL OR p.patientNo.value = :patientNo)
              AND (:status IS NULL OR r.reservationStatus = :status)
            ORDER BY r.reservationDate, r.reservationId
            """,
            List.of(DocumentColumn.center("예약번호", 22), PATIENT_NO, PATIENT_NAME, DOCTOR,
                    DocumentColumn.center("예약일시", 36), DocumentColumn.center("상태", 22)),
            Map.of(ReservationStatus.PENDING, "대기 중", ReservationStatus.CONFIRMED, "확인됨",
                    ReservationStatus.COMPLETED, "완료", ReservationStatus.CANCELLED, "취소"));

    static final ListDocument TREATMENTS = new ListDocument("진료 내역", "Treatment", """
            SELECT t.treatmentId, COALESCE(p.patientNo.value, cp.patientNo.value), COALESCE(p.patientName, cp.patientName),
                COALESCE(d.name, t.treatmentDept), u.name, t.treatmentType, t.treatmentDate, t.treatmentStatus
            FROM Treatments t LEFT JOIN t.patientEntity p LEFT JOIN t.checkInEntity c LEFT JOIN c.patientEntity cp
                LEFT JOIN t.departmentEntity d LEFT JOIN t.treatmentDoc u
            WHERE t.inttCd = :inttCd AND t.treatmentDate >= :start AND t.treatmentDate < :end
              AND (:patientNo IS NULL OR COALESCE(p.patientNo.value, cp.patientNo.value) = :patientNo)
              AND (:status IS NULL OR t.treatmentStatus = :status)
            ORDER BY t.treatmentDate, t.treatmentId
            """,
            List.of(DocumentColumn.center("진료번호", 22), PATIENT_NO, PATIENT_NAME, DEPARTMENT, DOCTOR,
                    DocumentColumn.center("유형", 18), DocumentColumn.center("진료일시", 36), DocumentColumn.center("상태", 22)),
            Map.of(TreatmentStatus.PENDING, "대기", TreatmentStatus.IN_PROGRESS, "진행 중",
                    TreatmentStatus.COMPLETED, "완료", TreatmentStatus.CANCELLED, "취소",
                    TreatmentType.OUTPATIENT, "외래", TreatmentType.INPATIENT, "입원", TreatmentType.EMERGENCY, "응급"));

    static final ListDocument PRESCRIPTIONS = new ListDocument("처방 내역", "Prescription", """
            SELECT r.prescriptionId, p.patientNo.value, p.patientName, u.name, r.prescriptionType, r.prescriptionDate,
                r.prescriptionStatus
            FROM Prescription r JOIN r.patientEntity p LEFT JOIN r.prescriptionDoc u
            WHERE r.inttCd = :inttCd AND r.prescriptionDate >= :start AND r.prescriptionDate < :end
              AND (:patientNo IS NULL OR p.patientNo.value = :patientNo)
              AND (:status IS NULL OR r.prescriptionStatus = :status)
            ORDER BY r.prescriptionDate, r.prescriptionId
            """,
            List.of(DocumentColumn.center("처방번호", 22), PATIENT_NO, PATIENT_NAME, DocumentColumn.center("처방 의사", 28),
                    DocumentColumn.center("유형", 18), DocumentColumn.center("처방일시", 36), DocumentColumn.center("상태", 24)),
            Map.of(PrescriptionStatus.PENDING, "대기", PrescriptionStatus.PRESCRIBED, "처방 완료",
                    PrescriptionStatus.DISPENSED, "조제 완료", PrescriptionStatus.CANCELLED, "취소",
                    PrescriptionType.OUTPATIENT, "외래", PrescriptionType.INPATIENT, "입원", PrescriptionType.EMERGENCY, "응급"));

    private VisitListDocuments() {
    }
}
