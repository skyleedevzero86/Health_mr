package com.sleekydz86.care.visitconfirmation.entity;

import com.sleekydz86.care.visitconfirmation.dto.VisitConfirmationRequest;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity(name = "VisitConfirmation")
@Table(name = "visit_confirmation")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VisitConfirmationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "confirmation_id")
    private Long confirmationId;

    @Column(name = "intt_cd", nullable = false, length = 10, updatable = false)
    private String inttCd;

    @Column(name = "patient_no", nullable = false, updatable = false)
    private Long patientNo;

    @Column(name = "doctor_id", nullable = false, updatable = false)
    private Long doctorId;

    @Column(name = "visit_from", nullable = false)
    private LocalDate visitFrom;

    @Column(name = "visit_to", nullable = false)
    private LocalDate visitTo;

    @Column(name = "purpose", length = 100)
    private String purpose;

    @Column(name = "created_by", nullable = false, updatable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "revision", nullable = false)
    private int revision;

    public static VisitConfirmationEntity write(String inttCd, Long patientNo, Long doctorId, VisitConfirmationRequest request) {
        VisitConfirmationEntity confirmation = new VisitConfirmationEntity();
        confirmation.inttCd = inttCd;
        confirmation.patientNo = patientNo;
        confirmation.doctorId = doctorId;
        confirmation.createdBy = doctorId;
        confirmation.createdAt = LocalDateTime.now();
        confirmation.change(request);
        return confirmation;
    }

    public void change(VisitConfirmationRequest request) {
        visitFrom = request.visitFrom();
        visitTo = request.visitTo();
        purpose = request.purpose() == null || request.purpose().isBlank() ? null : request.purpose().strip();
        revision++;
        updatedAt = LocalDateTime.now();
    }
}
