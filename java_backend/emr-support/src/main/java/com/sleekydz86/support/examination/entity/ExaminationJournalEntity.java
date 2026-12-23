package com.sleekydz86.support.examination.entity;

import org.hibernate.annotations.SQLRestriction;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.sleekydz86.domain.common.entity.BaseEntity;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.support.equipment.entity.EquipmentEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Entity(name = "Examination_Journal")
@Table(name = "examination_journal")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Builder
@SQLRestriction("cancelled_at IS NULL")
public class ExaminationJournalEntity extends BaseEntity {

    @Column(name = "cancelled_at", updatable = false)
    private java.time.LocalDateTime cancelledAt;

    @Column(name = "cancelled_by", updatable = false)
    private Long cancelledBy;

    @Column(name = "cancel_reason", updatable = false, length = 200)
    private String cancelReason;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "examination_journal_id", nullable = false)
    private Long examinationJournalId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "examination_id", referencedColumnName = "examination_id", nullable = false)
    private ExaminationEntity examinationEntity;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "patient_no", referencedColumnName = "patient_no", nullable = false)
    private PatientEntity patientEntity;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "treatment_id", referencedColumnName = "treatment_id", nullable = false)
    private TreatmentEntity treatmentEntity;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", referencedColumnName = "id", nullable = false)
    private UserEntity userEntity;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "equipment_id", referencedColumnName = "equipment_id", nullable = false)
    private EquipmentEntity equipmentEntity;

    @Column(name = "examination_time")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm")
    private LocalDateTime examinationTime;

    @Column(name = "examination_equipment_usage")
    private Boolean examinationEquipmentUsage;

    @Column(name = "examination_notes", columnDefinition = "TEXT")
    private String examinationNotes;
}

