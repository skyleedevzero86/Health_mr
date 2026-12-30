package com.sleekydz86.care.opinion.entity;

import com.sleekydz86.care.opinion.dto.MedicalOpinionRequest;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity(name = "MedicalOpinion")
@Table(name = "medical_opinion")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MedicalOpinionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "opinion_id")
    private Long opinionId;

    @Column(name = "intt_cd", nullable = false, length = 10, updatable = false)
    private String inttCd;

    @Column(name = "treatment_id", nullable = false, updatable = false)
    private Long treatmentId;

    @Column(name = "patient_no", nullable = false, updatable = false)
    private Long patientNo;

    @Column(name = "doctor_id", nullable = false, updatable = false)
    private Long doctorId;

    @Column(name = "diagnosis", nullable = false, length = 200)
    private String diagnosis;

    @Column(name = "content", nullable = false, columnDefinition = "TEXT")
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(name = "diagnosis_kind", nullable = false, columnDefinition = "VARCHAR(10)")
    private DiagnosisKind diagnosisKind;

    @Column(name = "onset_date")
    private LocalDate onsetDate;

    @Column(name = "admission_from")
    private LocalDate admissionFrom;

    @Column(name = "admission_to")
    private LocalDate admissionTo;

    @Column(name = "visit_from")
    private LocalDate visitFrom;

    @Column(name = "visit_to")
    private LocalDate visitTo;

    @Column(name = "device_name", length = 100)
    private String deviceName;

    @Column(name = "device_from")
    private LocalDate deviceFrom;

    @Column(name = "device_to")
    private LocalDate deviceTo;

    @Column(name = "submit_to", length = 100)
    private String submitTo;

    @Column(name = "note", columnDefinition = "TEXT")
    private String note;

    @Column(name = "revision_no", nullable = false)
    private int revisionNo;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public static MedicalOpinionEntity write(String inttCd, Long treatmentId, Long patientNo, Long doctorId, MedicalOpinionRequest request) {
        MedicalOpinionEntity opinion = new MedicalOpinionEntity();
        opinion.inttCd = inttCd;
        opinion.treatmentId = treatmentId;
        opinion.patientNo = patientNo;
        opinion.doctorId = doctorId;
        opinion.createdAt = LocalDateTime.now();
        opinion.change(request);
        return opinion;
    }

    public void change(MedicalOpinionRequest request) {
        diagnosis = request.diagnosis().strip();
        content = request.content().strip();
        diagnosisKind = request.diagnosisKind();
        onsetDate = request.onsetDate();
        admissionFrom = request.admissionFrom();
        admissionTo = request.admissionTo();
        visitFrom = request.visitFrom();
        visitTo = request.visitTo();
        deviceName = optional(request.deviceName());
        deviceFrom = request.deviceFrom();
        deviceTo = request.deviceTo();
        submitTo = optional(request.submitTo());
        note = optional(request.note());
        revisionNo++;
        updatedAt = LocalDateTime.now();
    }

    private static String optional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
