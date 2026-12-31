package com.sleekydz86.support.examination.entity;

import org.hibernate.annotations.SQLRestriction;
import com.sleekydz86.domain.common.entity.BaseEntity;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.LocalDate;

@Entity(name = "Examination_Result")
@Table(name = "examination_result")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Builder
@SQLRestriction("cancelled_at IS NULL")
public class ExaminationResultEntity extends BaseEntity {

    @Column(name = "cancelled_at", updatable = false)
    private java.time.LocalDateTime cancelledAt;

    @Column(name = "cancelled_by", updatable = false)
    private Long cancelledBy;

    @Column(name = "cancel_reason", updatable = false, length = 200)
    private String cancelReason;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "examination_result_id", nullable = false)
    private Long examinationResultId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "examination_id", referencedColumnName = "examination_id", nullable = false)
    private ExaminationEntity examinationEntity;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_no", referencedColumnName = "patient_no", nullable = false)
    private PatientEntity patientEntity;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "treatment_id", referencedColumnName = "treatment_id", nullable = false)
    private TreatmentEntity treatmentEntity;

    @Column(name = "examination_date")
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate examinationDate;

    @Column(name = "examination_result", columnDefinition = "TEXT")
    private String examinationResult;

    @Column(name = "examination_normal")
    private Boolean examinationNormal;

    @Column(name = "examination_notes", columnDefinition = "TEXT")
    private String examinationNotes;

    @Column(name = "result_unit", length = 30)
    private String resultUnit;

    @Column(name = "reference_range", length = 100)
    private String referenceRange;

    @Column(name = "confirmed_at")
    private java.time.LocalDateTime confirmedAt;

    @Column(name = "confirmed_by")
    private Long confirmedBy;

    public boolean isConfirmed() {
        return confirmedAt != null;
    }

    public void confirm(Long doctorId) {
        if (isConfirmed()) {
            throw new IllegalStateException("이미 확정한 검사 결과입니다.");
        }
        resultUnit = examinationEntity.getResultUnit();
        referenceRange = examinationEntity.getReferenceRange();
        confirmedAt = java.time.LocalDateTime.now();
        confirmedBy = doctorId;
    }

    public void unconfirm() {
        if (!isConfirmed()) {
            throw new IllegalStateException("확정하지 않은 검사 결과입니다.");
        }
        resultUnit = null;
        referenceRange = null;
        confirmedAt = null;
        confirmedBy = null;
    }
}
